package io.github.lbkones.storage;

import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.context.api.storage.StoredFile;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 托管文件的唯一业务入口，按存储名称路由，登记与对象写入分阶段完成。
 * 数据库短事务与调用方业务事务隔离。业务失败时由调用方按文件编号补偿删除。
 * 无请求级共享状态，存储客户端和数据源均由外部容器持有。
 */
public final class ManagedFileStorage implements FileStorage, AutoRegisterContext {
    private static final String UPLOADING = "UPLOADING";
    private static final String READY = "READY";
    private static final String DELETING = "DELETING";

    private final StorageManager stores;
    private final IDBAccess orm;
    private final TransactionTemplate transactions;
    private final int redirectSeconds;

    /**
     * 绑定主库及本容器的存储管理器。远程流传输不占用登记事务的数据库连接。
     *
     * @param stores 已初始化的实例集合
     * @param source 主数据源
     * @param redirectSeconds 临时下载链接的有效秒数
     */
    ManagedFileStorage(StorageManager stores, DataSource source, int redirectSeconds) {
        this.stores = stores;
        this.redirectSeconds = redirectSeconds;
        orm = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
        transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 注册单个路由服务，按内部接口查找时不受存储实例数量影响。
     *
     * @param context 当前应用上下文
     */
    @Override
    public void registerToContext(Easy4jContext context) {
        context.register(this);
    }

    /**
     * 先登记随机键，再流式写入并计算摘要，最后条件发布。任一步失败均尝试撤销对象，
     * 清理失败时保留可重试的删除记录，并向调用方保留原始异常。
     *
     * @param store 指定实例，空则用默认值
     * @param name 展示文件名，禁止路径和控制字符
     * @param contentType 媒体类型，缺省为二进制
     * @param source 调用方持有的原始字节流
     * @param size 精确字节数，不得为负
     * @param visibility 文件的访问范围
     * @return 上传完成后的不可变文件快照
     * @throws IOException 流读取、字节数校验或存储写入失败
     */
    @Override
    public StoredFile upload(String store, String name, String contentType, InputStream source,
                             long size, Visibility visibility) throws IOException {
        CheckUtils.notNull(source, "source");
        CheckUtils.notNull(visibility, "visibility");
        CheckUtils.checkTrue(size < 0, "文件大小不合法");
        CheckUtils.checkTrue(StrUtil.isBlank(name) || name.length() > 255 || name.contains("/") || name.contains("\\")
                || name.chars().anyMatch(Character::isISOControl), "文件名不合法");
        String mime = StrUtil.blankToDefault(contentType, "application/octet-stream");
        CheckUtils.checkTrue(mime.length() > 128 || !mime.matches("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+"),
                "文件媒体类型不合法");
        String target = StrUtil.blankToDefault(store, stores.defaultStore());
        var backend = stores.store(target);
        String id = UUID.randomUUID().toString().replace("-", "");
        var record = new StorageFileRecord();
        record.setFileId(id);
        record.setStoreName(target);
        record.setObjectKey("managed/" + id.substring(0, 2) + "/" + id);
        record.setOriginalName(name);
        record.setContentType(mime);
        record.setFileSize(size);
        record.setPublicRead(visibility == Visibility.PUBLIC ? 1 : 0);
        record.setFileState(UPLOADING);
        record.setCreatedAt(SystemClock.now());
        var input = new DigestInputStream(source, digest());
        transactions.executeWithoutResult(tx -> orm.save(record, StorageFileRecord.class));
        try {
            backend.put(record.getObjectKey(), input, size, mime);
            if (input.read() != -1) throw new IOException("文件超过声明长度");
            record.setSha256(HexFormat.of().formatHex(input.getMessageDigest().digest()));
            transactions.executeWithoutResult(tx -> CheckUtils.checkUpdate(orm.update(UpdateBuild.get()
                    .set(true, "sha256", record.getSha256()).set(true, "file_state", READY)
                    .eq("file_id", id).eq("file_state", UPLOADING), StorageFileRecord.class) == 1));
            return snapshot(record);
        } catch (IOException | RuntimeException failure) {
            try {
                remove(record, UPLOADING);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * 创建本次上传独占的增量摘要器，不缓存文件内容。
     *
     * @return 新的 SHA-256 实例
     * @throws IllegalStateException JDK 缺少必需算法
     */
    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("无法初始化 SHA-256", failure);
        }
    }

    /**
     * 将元数据转换为内部快照，物理对象键不对业务暴露。
     *
     * @param row 通过上传校验、已发布或正在删除的记录
     * @return 私有文件和待清理文件的固定地址为空
     */
    private StoredFile snapshot(StorageFileRecord row) {
        return new StoredFile(row.getFileId(), row.getStoreName(), row.getOriginalName(), row.getContentType(),
                row.getFileSize(), row.getSha256(), row.getCreatedAt(),
                Integer.valueOf(1).equals(row.getPublicRead()) && !DELETING.equals(row.getFileState())
                        ? URL_PREFIX + row.getFileId() : null);
    }

    /**
     * 分页查询指定存储中已发布或等待删除重试的托管文件。控制台仅接收文件快照和重试标志。
     *
     * @param store 已验证的存储实例名
     * @param name 原始文件名片段，空则不筛选
     * @param page 已校验页码及每页上限的分页参数
     * @return 按登记时间和文件编号降序排列的分页结果，不包含对象键
     */
    PageRes list(String store, String name, Page<StorageFileRecord> page) {
        var result = orm.queryPage(WhereBuild.get().eq("store_name", store)
                        .in("file_state", List.of(READY, DELETING))
                        .like(StrUtil.isNotBlank(name), "original_name", name)
                        .desc("created_at", "file_id"),
                page, StorageFileRecord.class);
        /*
         * 部分数据库按不区分大小写的规则比较字符串。只向当前实例的页面返回名称严格匹配的记录。
         */
        return result.setRecords(result.getRecords(StorageFileRecord.class).stream()
                .filter(row -> store.equals(row.getStoreName()))
                .map(row -> Map.of("file", snapshot(row), "deleting", DELETING.equals(row.getFileState())))
                .toList());
    }

    /**
     * 只查询已发布文件，拒绝将路径等非标识内容用于数据库查询。
     *
     * @param id 文件编号
     * @return 可选元数据
     */
    private Optional<StorageFileRecord> ready(String id) {
        if (id == null || !id.matches("[0-9a-f]{32}")) return Optional.empty();
        return Optional.ofNullable(orm.queryOne(WhereBuild.get().eq("file_id", id).eq("file_state", READY),
                StorageFileRecord.class));
    }

    /**
     * 查询已发布的文件。
     *
     * @param id 文件编号
     * @return 不存在或正在处理时为空
     */
    @Override
    public Optional<StoredFile> find(String id) {
        return ready(id).map(this::snapshot);
    }

    /**
     * 读取托管文件，包括私有文件，调用方须先校验业务访问权限。
     *
     * @param id 文件编号
     * @return 由调用方关闭的流
     * @throws IOException 文件不存在或存储读取失败
     */
    @Override
    public InputStream open(String id) throws IOException {
        var row = ready(id).orElseThrow(() -> new FileNotFoundException("文件不存在"));
        return stores.store(row.getStoreName()).open(row.getObjectKey());
    }

    /**
     * 仅为公开文件生成临时地址，目录存储由受控的流接口响应。
     *
     * @param id 文件编号
     * @return 云端临时 GET 地址，目录后端为空
     * @throws IOException 文件不可见或签名失败
     */
    Optional<URI> redirect(String id) throws IOException {
        var row = ready(id).filter(value -> Integer.valueOf(1).equals(value.getPublicRead()))
                .orElseThrow(() -> new FileNotFoundException("文件不存在"));
        return stores.store(row.getStoreName()).downloadUrl(row.getObjectKey(), redirectSeconds);
    }

    /**
     * 通过条件更新撤销访问。同一文件并发删除时允许重复清理已失效的对象。
     *
     * @param id 文件编号
     * @return 找不到文件、上传尚未完成或竞争失败时为假
     * @throws IOException 删除对象失败，重试使用同一文件编号
     */
    @Override
    public boolean delete(String id) throws IOException {
        return delete(null, id);
    }

    /**
     * 校验存储归属后删除文件，允许按原实例和文件编号继续清理失败的删除。
     *
     * @param store 控制台显式选择的实例，内部接口传空表示按文件编号自动定位
     * @param id 文件编号
     * @return 不存在、实例不符、上传中或竞争失败时返回假
     * @throws IOException 存储后端未能完成删除
     */
    boolean delete(String store, String id) throws IOException {
        if (id == null || !id.matches("[0-9a-f]{32}")) return false;
        var row = orm.queryByPrimaryKey(id, StorageFileRecord.class);
        return row != null && (store == null || store.equals(row.getStoreName()))
                && !UPLOADING.equals(row.getFileState()) && remove(row, row.getFileState());
    }

    /**
     * 先提交删除状态再调用后端。仅在对象删除成功后清理登记，保留失败重试所需的对象键。
     *
     * @param row 待清理文件
     * @param expected 当前预期状态
     * @return 已完成对象清理时为真
     * @throws IOException 后端删除失败
     */
    private boolean remove(StorageFileRecord row, String expected) throws IOException {
        String id = row.getFileId();
        if (!DELETING.equals(expected) && !Boolean.TRUE.equals(transactions.execute(tx ->
                orm.update(UpdateBuild.get().set(true, "file_state", DELETING).eq("file_id", id)
                        .eq("file_state", expected), StorageFileRecord.class) == 1))) return false;
        stores.store(row.getStoreName()).delete(row.getObjectKey());
        transactions.executeWithoutResult(tx -> orm.delete(WhereBuild.get().eq("file_id", id)
                .eq("file_state", DELETING), StorageFileRecord.class));
        return true;
    }
}
