package io.github.lbkones.storage;

import io.github.lbkones.base.properties.StorageProperties.Type;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.text.StrUtil;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.stream.IntStream;

/**
 * 管理专用本地目录或操作系统已挂载的 NFS 目录。按请求打开文件，实例本身不持有文件句柄。
 * 目录须由服务独占写权限，不能允许不受信任的进程替换路径组件。写入在同目录原子发布。
 */
final class DirectoryStorage implements StorageBackend {
    private static final Object[] PUBLISH_LOCKS = IntStream.range(0, 64).mapToObj(i -> new Object()).toArray();
    private final Type type;
    private final Path root;

    /**
     * 创建本地目录或检查已有挂载点，不执行系统挂载命令。
     *
     * @param type 本地或 NFS
     * @param directory 存储根目录，必须是绝对路径
     * @throws IOException 目录不可用或 NFS 挂载目录缺失
     */
    DirectoryStorage(Type type, String directory) throws IOException {
        CheckUtils.checkTrue(StrUtil.isBlank(directory), "存储根目录不能为空");
        Path location = Path.of(directory).normalize();
        CheckUtils.checkTrue(!location.isAbsolute() || location.getParent() == null, "存储必须使用独立绝对目录");
        if (type == Type.LOCAL) {
            Files.createDirectories(location);
        }
        if (!Files.isDirectory(location, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("存储根目录不存在或为链接");
        }
        this.root = location.toRealPath();
        this.type = type;
    }

    /**
     * 解析已有目录，写入时逐层创建父目录。拒绝链接、目录联接及越出根目录的路径。
     *
     * @param key 已由调用方指定的对象键
     * @param create 是否创建缺失的父目录
     * @return 位于根目录内的文件路径
     * @throws IOException 路径包含链接、父目录缺失或无法创建
     */
    private Path resolve(String key, boolean create) throws IOException {
        StorageChecks.key(key);
        Path file = root.resolve(key);
        Path current = root;
        for (Path component : root.relativize(file.getParent())) {
            current = current.resolve(component);
            if (create && !Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createDirectory(current);
                } catch (FileAlreadyExistsException concurrent) {
                    /*
                     * 并发上传可抢先创建父目录，仍须按已有目录执行下方检查。
                     */
                }
            }
            if (!current.equals(current.toRealPath()) || Files.isSymbolicLink(current)) {
                throw new IOException("存储目录不允许链接");
            }
        }
        if (Files.isSymbolicLink(file) || Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("对象不能为目录或链接");
        }
        return file;
    }

    /**
     * 返回目录所属的存储类型。
     *
     * @return 本地或 NFS
     */
    @Override
    public Type type() {
        return type;
    }

    /**
     * 先写同目录临时文件，完整写入后原子替换。中断或输入不足时保留原对象。
     *
     * @param key 对象键
     * @param data 调用方持有的输入流
     * @param size 指定字节数，传 -1 时持续读取至文件末尾
     * @param contentType 元数据服务负责记录，裸目录按扩展名探测
     * @throws IOException 写入失败或文件系统不支持原子替换
     */
    @Override
    public void put(String key, InputStream data, long size, String contentType) throws IOException {
        CheckUtils.notNull(data, "data");
        CheckUtils.checkTrue(size < -1, "未知长度使用 -1");
        Path file = resolve(key, true);
        Path temp = Files.createTempFile(file.getParent(), StorageChecks.TEMP_PREFIX, ".tmp");
        try {
            try (var output = Files.newOutputStream(temp)) {
                if (size == -1) {
                    data.transferTo(output);
                } else {
                    byte[] buffer = new byte[65536];
                    long remaining = size;
                    while (remaining > 0) {
                        int count = data.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                        if (count < 0) {
                            throw new EOFException("上传数据不足声明长度");
                        }
                        output.write(buffer, 0, count);
                        remaining -= count;
                    }
                }
            }
            /*
             * Windows 同时替换同一目标时可能返回 AccessDeniedException。只串行化最终改名，
             * 文件内容仍可并行写入。固定数量的锁不会随上传的对象数增长。
             */
            synchronized (PUBLISH_LOCKS[Math.floorMod(file.hashCode(), PUBLISH_LOCKS.length)]) {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * 在独立文件通道上定位，用有限长度的流防止越过请求区间。
     *
     * @param key 对象键
     * @param offset 起始字节偏移
     * @param length 长度，-1 表示至末尾
     * @return 关闭时一并释放通道的输入流
     * @throws IOException 文件缺失或偏移越界
     */
    @Override
    public InputStream open(String key, long offset, long length) throws IOException {
        StorageChecks.range(offset, length);
        FileChannel channel = FileChannel.open(resolve(key, false),
                StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
        try {
            if (offset > 0 && offset >= channel.size()) {
                throw new EOFException("读取偏移超出对象长度");
            }
            InputStream stream = Channels.newInputStream(channel.position(offset));
            return length == -1 ? stream : new RangeInputStream(stream, length);
        } catch (IOException | RuntimeException failure) {
            channel.close();
            throw failure;
        }
    }

    /**
     * 读取常规文件属性，缺失文件或父目录视为未找到。
     *
     * @param key 对象键
     * @return 可选属性
     * @throws IOException 无权访问或路径无效
     */
    @Override
    public Optional<StorageObject> stat(String key) throws IOException {
        try {
            Path file = resolve(key, false);
            var info = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return Optional.of(new StorageObject(key, info.size(), info.lastModifiedTime().toInstant(),
                    Files.probeContentType(file), null));
        } catch (NoSuchFileException missing) {
            return Optional.empty();
        }
    }

    /**
     * 遍历文件时不跟随链接，只保留本页候选，避免大目录占用与文件数成正比的内存。
     *
     * @param prefix 键前缀，空表示全部
     * @param after 排他的上一页游标，首页为空
     * @param limit 每页 1 至 1000 条
     * @return 按键排序的快照，忽略正在写入及已被并发删除的文件
     * @throws IOException 目录遍历或文件属性读取失败
     */
    @Override
    public List<StorageObject> list(String prefix, String after, int limit) throws IOException {
        StorageChecks.page(limit);
        var order = Comparator.comparing(StorageObject::key);
        var page = new PriorityQueue<>(limit, order.reversed());
        try (var stream = Files.find(root, Integer.MAX_VALUE, (path, attrs) -> attrs.isRegularFile())) {
            var paths = stream.iterator();
            while (paths.hasNext()) {
                Path path = paths.next();
                String key = root.relativize(path).toString().replace('\\', '/');
                if (path.getFileName().toString().startsWith(StorageChecks.TEMP_PREFIX)
                        || prefix != null && !key.startsWith(prefix)
                        || after != null && key.compareTo(after) <= 0) {
                    continue;
                }
                stat(key).ifPresent(page::add);
                if (page.size() > limit) {
                    page.remove();
                }
            }
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
        return page.stream().sorted(order).toList();
    }

    /**
     * 通过完整写入流程复制，拒绝指向同一文件的两个键。
     *
     * @param from 来源键
     * @param to 目标键
     * @throws IOException 文件读取或写入失败
     */
    @Override
    public void copy(String from, String to) throws IOException {
        Path source = checkTarget(from, this, to);
        try (var input = open(from)) {
            put(to, input, Files.size(source), null);
        }
    }

    /**
     * 删除文件，保留可能被其他对象共用的父目录。
     *
     * @param key 对象键
     * @throws IOException 文件删除失败
     */
    @Override
    public void delete(String key) throws IOException {
        try {
            Files.deleteIfExists(resolve(key, false));
        } catch (NoSuchFileException missing) {
            /*
             * 父目录已不存在，满足幂等删除契约。
             */
        }
    }

    /**
     * 拒绝同一文件的别名，包括不同挂载配置指向同一路径或文件系统硬链接的情况。
     *
     * @param from 来源对象键
     * @param destination 目标目录实例，可与当前实例相同
     * @param to 目标对象键
     * @return 已校验的来源路径
     * @throws IOException 路径解析或文件身份核对失败
     */
    Path checkTarget(String from, DirectoryStorage destination, String to) throws IOException {
        Path source = resolve(from, false);
        Path target = destination.resolve(to, true);
        CheckUtils.checkTrue(source.equals(target) || Files.exists(target) && Files.isSameFile(source, target),
                "来源与目标必须不同");
        return source;
    }

    /**
     * 目录不能向外暴露物理路径，由固定地址接口流式读取。
     *
     * @param key 对象键
     * @param seconds 有效秒数
     * @return 始终为空
     */
    @Override
    public Optional<URI> downloadUrl(String key, int seconds) {
        StorageChecks.key(key);
        StorageChecks.expiry(seconds);
        return Optional.empty();
    }

    /**
     * 文件句柄随各次调用释放，本实例无需额外清理。
     */
    @Override
    public void close() {
    }
}
