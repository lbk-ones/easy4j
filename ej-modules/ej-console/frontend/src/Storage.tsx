import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Empty, Input, Modal, Pagination, Radio, Select, Spin, Tag, message } from 'antd';
import {
  CopyOutlined, DeleteOutlined, DownloadOutlined, EyeOutlined, FileImageOutlined, FileOutlined,
  FilePdfOutlined, FileTextOutlined, FolderOpenOutlined, ReloadOutlined, UploadOutlined,
} from '@ant-design/icons';
import './storage.less';

type StoredFile = {
  id: string; name: string; store: string; url: string | null; size: number | string;
  contentType: string; createdAt: number | string; sha256: string | null;
};
type Entry = {file: StoredFile; deleting: boolean};
type Directory = {
  store: string; defaultStore: string; stores: {name: string; type: string}[]; contextPath: string;
  page: {total: number | string; pageSize: number | string; records: Entry[]};
};
type Preview = {url?: string; text?: string; error?: string};

function bytes(value: string | number) {
  const size = Number(value);
  const unit = Math.max(0, Math.min(4, Math.floor(Math.log2(size || 1) / 10)));
  return (size / 1024 ** unit).toFixed(unit ? 1 : 0) + ' ' + ['B', 'KiB', 'MiB', 'GiB', 'TiB'][unit];
}

function format(file: StoredFile) {
  const type = file.contentType.toLowerCase();
  if (/^image\/(png|jpeg|gif|webp|avif|bmp)$/.test(type)) return 'image';
  if (/^audio\/(mpeg|wav|ogg|mp4|webm|flac)$/.test(type)) return 'audio';
  if (/^video\/(mp4|ogg|webm)$/.test(type)) return 'video';
  if (type === 'application/pdf') return 'pdf';
  if (/^(text\/|application\/(json|xml|javascript)$|image\/svg\+xml$)/.test(type)
    || /\.(txt|md|log|csv|json|yml|yaml|properties|xml)$/i.test(file.name)) return 'text';
  return 'binary';
}

function download(file: StoredFile) {
  return 'api/storage/file?' + new URLSearchParams({ store: file.store, id: file.id });
}

async function request(path: string, init?: RequestInit) {
  const response = await fetch('api/storage' + path, { credentials: 'same-origin', ...init });
  const data = await response.json().catch(() => null);
  if (!response.ok || !data || data.status === 0) {
    throw new Error(data?.message || '文件服务不可用，请检查存储配置与控制台登录状态');
  }
  return data;
}

/*
 * 仅允许浏览器直接解码明确支持的媒体类型。HTML、SVG 和 XML 均作为文本节点展示。
 * 离开预览时终止未完成请求并释放临时 URL，私有文件无需生成对外地址。
 */
function FilePreview({file, close}: {file: StoredFile; close: () => void}) {
  const [content, setContent] = useState<Preview>();
  const kind = format(file);
  const limit = (kind === 'text' ? 1 : 32) * 1024 * 1024;
  const unavailable = kind === 'binary' ? '当前格式不支持在线预览，请下载后查看。'
    : Number(file.size) > limit ? '文件超过预览上限 ' + bytes(limit) + '，请下载后查看。' : '';
  useEffect(() => {
    if (unavailable) return;
    const controller = new AbortController();
    let url = '';
    fetch(download(file), { signal: controller.signal, credentials: 'same-origin' })
      .then(async response => {
        if (!response.ok || response.headers.get('Content-Type') !== 'application/octet-stream') {
          throw new Error('读取失败，文件可能已删除');
        }
        const blob = await response.blob();
        if (blob.size !== Number(file.size)) throw new Error('文件长度与记录不符');
        if (kind === 'text') {
          const text = await blob.text();
          if (!controller.signal.aborted) setContent({text});
        } else {
          if (kind === 'pdf' && await blob.slice(0, 5).text() !== '%PDF-') throw new Error('PDF 格式不正确');
          if (controller.signal.aborted) return;
          url = URL.createObjectURL(blob.slice(0, blob.size, file.contentType));
          setContent({url});
        }
      }).catch(error => { if (!controller.signal.aborted) setContent({error: error.message}); });
    return () => { controller.abort(); if (url) URL.revokeObjectURL(url); };
  }, [file, kind, unavailable]);
  const unreadable = () => setContent({error: '浏览器无法读取此文件，请下载后查看。'});
  return <Modal open width={800} onCancel={close} title={<span className="storage-filename">{file.name}</span>}
    footer={<Button href={download(file)} download={file.name} type="primary" icon={<DownloadOutlined />}>下载文件</Button>}>
    <div className="storage-preview">
      {unavailable || content?.error ? <Empty description={unavailable || content?.error} /> : !content ? <Spin /> :
        kind === 'text' ? <pre>{content.text || '空文件'}</pre> :
        kind === 'image' ? <img alt={file.name} src={content.url} onError={unreadable} /> :
        kind === 'video' ? <video controls src={content.url} onError={unreadable} /> :
        kind === 'audio' ? <audio controls src={content.url} onError={unreadable} /> :
        <iframe title={file.name} src={content.url} referrerPolicy="no-referrer" />}
    </div>
    <div className="storage-info">
      <div>{file.contentType} · {bytes(file.size)} · {file.store}</div>
      <div>文件 ID　{file.id}</div>
      {file.sha256 && <div>SHA-256　{file.sha256}</div>}
    </div>
  </Modal>;
}

export default function Storage() {
  const [notice, holder] = message.useMessage();
  const input = useRef<HTMLInputElement>(null);
  const [directory, setDirectory] = useState<Directory>();
  const [filter, setFilter] = useState({store: '', name: '', page: 1});
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [preview, setPreview] = useState<StoredFile>();
  const [manualLink, setManualLink] = useState('');
  const [removing, setRemoving] = useState<StoredFile>();
  const [uploads, setUploads] = useState<File[]>([]);
  const [visibility, setVisibility] = useState('PRIVATE');
  const [busy, setBusy] = useState(false);
  const [dialogError, setDialogError] = useState('');
  const store = filter.store || directory?.defaultStore || '';
  const view = directory?.store === store ? directory.page : undefined;

  useEffect(() => {
    const controller = new AbortController();
    setError('');
    setLoading(true);
    const params = new URLSearchParams({name: filter.name, page: String(filter.page)});
    if (filter.store) params.set('store', filter.store);
    request('?' + params, {signal: controller.signal}).then((data: Directory) => {
      if (controller.signal.aborted) return;
      const last = Math.max(1, Math.ceil(Number(data.page.total) / Number(data.page.pageSize)));
      if (filter.page > last) setFilter({...filter, page: last});
      else setDirectory(data);
    }).catch(failure => { if (!controller.signal.aborted) setError(failure.message); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [filter]);

  async function copy(file: StoredFile) {
    if (!file.url || !directory) return;
    const address = window.location.origin + directory.contextPath + file.url;
    try {
      await navigator.clipboard.writeText(address);
      notice.success('已复制固定访问地址');
    } catch {
      setManualLink(address);
    }
  }

  async function upload() {
    if (busy || !uploads.length) return;
    setBusy(true);
    setDialogError('');
    let done = 0;
    try {
      /*
       * 顺序上传避免多路大流同时占用带宽。出错保留当前及尚未处理的文件，重试时不会重复创建成功项。
       */
      for (const file of uploads) {
        const params = new URLSearchParams({store, name: file.name, type: file.type || 'application/octet-stream', visibility});
        await request('/upload?' + params, {method: 'POST', body: file,
          headers: {'Content-Type': 'application/octet-stream', 'X-Storage-Admin': '1'}});
        setUploads(uploads.slice(++done));
      }
      notice.success('已上传 ' + done + ' 个文件');
    } catch (failure) {
      setDialogError((failure as Error).message);
    } finally {
      setBusy(false);
      if (done) {
        setKeyword('');
        setFilter({store, page: 1, name: ''});
      }
    }
  }

  async function remove() {
    if (!removing || busy) return;
    setBusy(true);
    setDialogError('');
    try {
      const params = new URLSearchParams({id: removing.id, store: removing.store});
      await request('/delete?' + params, {method: 'POST', headers: {'X-Storage-Admin': '1'}});
      setRemoving(undefined);
      notice.success('文件已删除');
    } catch (failure) {
      setDialogError((failure as Error).message);
    } finally {
      setBusy(false);
      setFilter({...filter});
    }
  }

  return <section className="storage">
    {holder}
    <div className="storage-heading">
      <h1>文件存储管理</h1>
      <input ref={input} type="file" multiple style={{display: 'none'}} onChange={event => {
        setDialogError('');
        setVisibility('PRIVATE');
        setUploads(Array.from(event.target.files || []));
        event.target.value = '';
      }} />
      <Button type="primary" size="large" icon={<UploadOutlined />} onClick={() => input.current?.click()}
        disabled={!view || busy || loading || !!error}>上传文件</Button>
    </div>
    <div className="storage-panel surface">
      <div className="storage-bar">
        <span className="storage-select"><FolderOpenOutlined /> 存储实例
          <Select value={store || undefined} aria-label="存储实例" disabled={busy || !directory}
            onChange={value => { setKeyword(''); setFilter({store: value, page: 1, name: ''}); }}
            options={directory?.stores.map(item => ({value: item.name,
              label: item.name + ' · ' + item.type + (directory.defaultStore === item.name ? '（默认）' : '')}))} />
        </span>
        <Input.Search aria-label="搜索文件名" placeholder="搜索文件名" allowClear value={keyword} maxLength={255}
          onChange={event => setKeyword(event.target.value)}
          onSearch={name => setFilter({store, page: 1, name: name.trim()})} />
        <Button icon={<ReloadOutlined />} aria-label="刷新" title="刷新" loading={loading}
          onClick={() => setFilter({...filter})} />
      </div>
      {error ? <Alert type="error" showIcon title={error} /> : <Spin spinning={loading}>
        <div className="storage-files">
          {view && !view.records.length && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={filter.name ? '未找到匹配的文件' : '当前实例还没有托管文件'} />}
          {view?.records.map(({file, deleting}) => {
            const kind = format(file);
            return <div className="storage-row" key={file.id}>
              <div className={'storage-icon ' + kind}>
                {kind === 'image' ? <FileImageOutlined /> : kind === 'text' ? <FileTextOutlined /> :
                  kind === 'pdf' ? <FilePdfOutlined /> : <FileOutlined />}
              </div>
              <div className="storage-name">
                <div><strong title={file.name}>{file.name}</strong>
                  {deleting ? <Tag color="orange">待清理</Tag> : file.url ? <Tag color="green">公开</Tag> : <Tag>私有</Tag>}
                </div>
                <small>{bytes(file.size)} · {new Date(Number(file.createdAt)).toLocaleString('zh-CN', {hour12: false})}</small>
              </div>
              <div className="storage-actions">
                {!deleting && <>
                  <Button type="text" icon={<EyeOutlined />} onClick={() => setPreview(file)}>预览</Button>
                  <Button type="text" icon={<DownloadOutlined />} href={download(file)} download={file.name}>下载</Button>
                  <Button type="text" icon={<CopyOutlined />} disabled={!file.url} onClick={() => copy(file)}
                    title={file.url ? '复制固定访问地址' : '私有文件没有公开地址'}>复制地址</Button>
                </>}
                <Button type="text" danger icon={<DeleteOutlined />} onClick={() => {setRemoving(file); setDialogError('');}}>
                  {deleting ? '重试删除' : '删除'}</Button>
              </div>
            </div>;
          })}
        </div>
        {view && <div className="storage-pages">
          <span>共 {view.total} 个托管文件</span>
          <Pagination size="small" current={filter.page} pageSize={Number(view.pageSize)} total={Number(view.total)}
            showSizeChanger={false} hideOnSinglePage onChange={page => setFilter({...filter, page})} />
        </div>}
      </Spin>}
    </div>

    {preview && <FilePreview file={preview} close={() => setPreview(undefined)} />}
    <Modal title="上传文件" open={!!uploads.length} confirmLoading={busy} okText="确认上传" onOk={upload}
      cancelButtonProps={{disabled: busy}} onCancel={() => !busy && setUploads([])}>
      <p className="storage-filename">目标实例　<strong>{store}</strong> · {uploads.length} 个文件{busy && '待完成'}</p>
      <div className="storage-selected">{uploads.map((file, i) =>
        <div key={i}><span className="storage-filename">{file.name}</span><small>{bytes(file.size)}</small></div>)}</div>
      <Radio.Group disabled={busy} value={visibility} onChange={event => setVisibility(event.target.value)}
        options={[{label: '私有', value: 'PRIVATE'}, {label: '公开', value: 'PUBLIC'}]} />
      <p>{visibility === 'PUBLIC' ? '任何持有固定访问地址的人都能查看文件。请确认文件可公开。' :
        '仅限已授权的内部服务和控制台管理员读取。需要复制固定地址时请选择公开。'}</p>
      {dialogError && <Alert type="error" showIcon title={dialogError} />}
    </Modal>
    <Modal title="确认删除文件" open={!!removing} okText="确认删除" okButtonProps={{danger: true}} confirmLoading={busy}
      cancelButtonProps={{disabled: busy}} onOk={remove} onCancel={() => !busy && setRemoving(undefined)}>
      <p className="storage-filename">将从 {removing?.store} 永久删除「{removing?.name}」。</p>
      <p>此操作会移除文件和元数据，已有业务引用将失效，无法撤销。</p>
      {dialogError && <Alert type="error" showIcon title={dialogError} />}
    </Modal>
    <Modal title="复制固定访问地址" open={!!manualLink} footer={null} onCancel={() => setManualLink('')}>
      <p>浏览器未允许写入剪贴板，请手动复制。</p>
      <Input readOnly value={manualLink} onFocus={event => event.target.select()} />
    </Modal>
  </section>;
}
