package io.github.lbkones.sauthadmin;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.context.api.storage.StoredFile;
import io.github.lbkones.sauth.rbac.RbacTables.Application;
import io.github.lbkones.pure.text.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * 一次应用管理操作的图标替换记录。文件服务按需从上下文取得，上传在租户写锁之外完成。
 * 不跨线程共享，随业务事务提交清理旧图标，回滚则补偿删除新文件。
 */
@Slf4j
@RequiredArgsConstructor
final class ApplicationIcons {
    static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_SIDE = 1024;
    private final Easy4jContext context;
    private Long appId;
    private StoredFile uploaded;
    private String previous;

    /**
     * 只接收有界的 PNG 或 JPEG，读取像素后重编码，舍弃元数据和尾部附加内容。
     *
     * @param app 上传开始时读取的租户应用
     * @param data 图标原始字节，最多 512 KiB
     * @throws IOException 解码、编码或上传失败
     * @throws EasyException 内容类型、长宽或大小不合规，或未安装文件服务
     */
    void upload(Application app, byte[] data) throws IOException {
        CheckUtils.checkTrue(data == null || data.length == 0 || data.length > MAX_BYTES, "图标不能超过 512 KiB");
        var storage = storage();
        appId = app.getAppId();
        byte[] png;
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data));
             var bytes = new ByteArrayOutputStream();
             var output = new MemoryCacheImageOutputStream(bytes)) {
            var readers = ImageIO.getImageReaders(input);
            CheckUtils.checkTrue(!readers.hasNext(), "仅支持 PNG 或 JPEG 图标");
            var reader = readers.next();
            try {
                /*
                 * 解压前检查尺寸，避免通过极小的压缩包申请大块像素内存。
                 */
                CheckUtils.checkTrue(!Set.of("png", "jpeg").contains(
                        reader.getFormatName().toLowerCase(Locale.ROOT)), "仅支持 PNG 或 JPEG 图标");
                reader.setInput(input, true, true);
                CheckUtils.checkTrue(reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE,
                        "图标的宽高均不得超过 1024 像素");
                CheckUtils.checkTrue(!ImageIO.write(reader.read(0), "png", output), "无法编码图标");
                output.flush();
                CheckUtils.checkTrue(bytes.size() > MAX_BYTES, "转换后的图标不能超过 512 KiB");
                png = bytes.toByteArray();
            } finally {
                reader.dispose();
            }
        }
        uploaded = storage.upload(null, "app-" + appId + ".png", "image/png",
                new ByteArrayInputStream(png), png.length, FileStorage.Visibility.PUBLIC);
    }

    /**
     * 在持有租户写锁后记录旧地址，拒绝将并发删除前的上传绑定到重建的同名应用。
     *
     * @param app 最新的租户应用记录
     * @param replace 是否绑定上传的图标，移除时为 false
     * @return 新的固定地址，移除时为空
     * @throws EasyException 没有真实上传或原应用已被替换
     */
    String replace(Application app, boolean replace) {
        CheckUtils.checkTrue(replace && (uploaded == null || !app.getAppId().equals(appId)
                || !(FileStorage.URL_PREFIX + uploaded.id()).equals(uploaded.url())), "图标与应用不匹配");
        previous = app.getIconUrl();
        return replace ? uploaded.url() : null;
    }

    /**
     * 独立事务结束后立即补偿。加入上层事务时等待真实提交结果，避免误删仍在使用的前后版本。
     *
     * @param success 本次管理操作是否正常完成
     */
    void complete(boolean success) {
        if (uploaded == null && StrUtil.isBlank(previous)) return;
        if (success && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                /**
                 * 只在结果确定时删除对应版本，不覆盖提交或回滚异常。
                 *
                 * @param status 外层事务结束状态
                 */
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_UNKNOWN) cleanup(status == STATUS_COMMITTED);
                }
            });
        } else {
            cleanup(success);
        }
    }

    /**
     * 只回收内部接口产生的固定文件编号，清理失败保留编号便于后续重试。
     *
     * @param committed 数据库是否已提交图标变更
     */
    private void cleanup(boolean committed) {
        String path = committed ? previous : uploaded == null ? null : uploaded.url();
        if (path == null || !path.startsWith(FileStorage.URL_PREFIX)) return;
        String id = path.substring(FileStorage.URL_PREFIX.length());
        if (!id.matches("[a-f0-9]{32}")) return;
        try {
            storage().delete(id);
        } catch (IOException | RuntimeException failure) {
            log.warn("应用图标清理失败，文件编号 {}", id, failure);
        }
    }

    /**
     * 仅通过上下文接口查找托管文件实现，目录管理无需依赖任一存储驱动。
     *
     * @return 当前应用的文件服务
     * @throws EasyException 未安装或未启用托管存储
     */
    private FileStorage storage() {
        CheckUtils.checkTrue(context == null || context.getMapOfType(FileStorage.class).isEmpty(),
                "请引入 ej-storage 并启用文件元信息与默认存储");
        return context.get(FileStorage.class);
    }
}
