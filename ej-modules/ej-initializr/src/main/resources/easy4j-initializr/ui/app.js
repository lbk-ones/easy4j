'use strict';

const byId = id => document.getElementById(id);
const form = byId('project');
const checked = name => [...form.querySelectorAll(`input[name="${name}"]:checked`)].map(el => el.value);
const choice = name => form.elements.namedItem(name).value;
let catalog;
let starter;
let packageEdited = false;
const extra = new Set();

/*
 * 文案只通过文本节点写入，目录和预览中出现的源码不会作为 HTML 执行。
 */
function node(tag, text, className) {
    const el = document.createElement(tag);
    if (className) el.className = className;
    if (text !== undefined) el.textContent = text;
    return el;
}

function card(name, value, title, subtitle, selected, single = false) {
    const label = node('label', undefined, 'option');
    const input = node('input');
    input.type = single ? 'radio' : 'checkbox';
    input.name = name;
    input.value = value;
    input.checked = selected;
    const copy = node('span');
    copy.append(node('strong', title), node('small', subtitle));
    label.append(input, copy);
    return label;
}

function changeStarter() {
    starter = catalog.starters[choice('starter')];
    /*
     * 切换 Starter 时只保留双方均允许的手选依赖。模板带来的功能和依赖重新计算。
     */
    for (const id of extra) if (!starter.modules.includes(id)) extra.delete(id);
    byId('search').value = '';
    byId('templates').replaceChildren(...Object.entries(starter.templates).map(([id, item], i) =>
        card('template', id, item.label, item.note, i === 0, true)));
    byId('includedTitle').textContent = `已包含的可选模块 (${starter.includes.length})`;
    byId('included').replaceChildren(...starter.includes.map(id => node('code', id)));
    changeTemplate();
}

function changeTemplate() {
    const selected = starter.templates[choice('template')].selected;
    byId('features').replaceChildren(...starter.features.map(id => {
        const item = catalog.features[id];
        return card('features', id, item.label, item.note.replace('{{artifact}}', '应用名'), selected.includes(id));
    }));
    update();
}

function update() {
    const features = checked('features');
    const derived = new Set(features.flatMap(id => catalog.features[id].dependencies));
    const selected = [...new Set([...extra, ...derived])].filter(id => catalog.modules[id]);
    const conflict = id => selected.find(other =>
        catalog.modules[id]?.conflicts.includes(other) || catalog.modules[other].conflicts.includes(id));
    for (const input of byId('features').querySelectorAll('input')) {
        const blocked = catalog.features[input.value].dependencies.map(conflict).find(Boolean);
        input.disabled = !input.checked && !!blocked;
        input.parentElement.title = input.disabled ? '与 ' + blocked + ' 不能同时启用' : '';
    }
    const query = byId('search').value.toLowerCase().trim();
    const groups = new Map();
    for (const id of starter.modules) {
        const item = catalog.modules[id];
        if (!(id + item.name + item.group).toLowerCase().includes(query)) continue;
        if (!groups.has(item.group)) groups.set(item.group, node('div', undefined, 'choices'));
        const linked = derived.has(id);
        const blocked = conflict(id);
        const opt = card('modules', id, item.name + (linked ? ' · 功能需要' : ''), id, linked || extra.has(id));
        opt.firstChild.disabled = linked || !!blocked;
        if (blocked) opt.title = '与 ' + blocked + ' 不能同时启用';
        if (item.note) opt.lastChild.append(node('small', item.note));
        groups.get(item.group).append(opt);
    }
    byId('modules').replaceChildren(...[...groups].flatMap(([name, group]) => [node('h3', name), group]));
    if (!groups.size) byId('modules').append(node('p', '没有匹配的附加模块。'));
    const count = starter.modules.filter(id => extra.has(id) || derived.has(id)).length;
    byId('moduleCount').textContent = `将添加 ${count} 个`;
    byId('featureCount').textContent = `已选 ${features.length} 项`;
    byId('filename').textContent = (byId('artifact').value || 'project') + '.zip';
    byId('coordinate').textContent = choice('starter');
    byId('summary').textContent = [starter.label, starter.templates[choice('template')].label,
        `${features.length} 项功能`, `${count} 个附加模块`].join(' · ');
    const config = Object.assign({}, starter.config, starter.templates[choice('template')].config,
        ...selected.map(id => catalog.modules[id].config),
        ...features.map(id => catalog.features[id].config));
    const vars = new Set(Object.values(config).flatMap(v => [...v.matchAll(/\$\{([A-Z_]+)\}/g)].map(m => m[1])));
    byId('hint').textContent = vars.size ? '启动前设置环境变量 ' + [...vars].join('、') : '';
    if (features.includes('noDdl') && (features.includes('sauthAdmin') || extra.has('ej-storage'))) {
        byId('hint').textContent += ' 已关闭内部建表，首次使用身份管理或固定地址请预建表或取消该选项。';
    }
    byId('error').textContent = '';
}

function project() {
    return {
        starter: choice('starter'), template: choice('template'), format: choice('format'),
        group: byId('group').value.trim(), artifact: byId('artifact').value.trim(),
        packageName: byId('packageName').value.trim(), version: byId('projectVersion').value.trim(),
        port: byId('port').valueAsNumber, features: checked('features'), modules: [...extra]
    };
}

function preview(files, model) {
    const tree = byId('tree');
    tree.replaceChildren();
    byId('previewTitle').textContent = model.artifact + ' / 文件预览';
    for (const [path, source] of Object.entries(files)) {
        if (path.endsWith('/')) continue;
        const button = node('button', path);
        button.onclick = () => {
            tree.querySelector('.active')?.classList.remove('active');
            button.classList.add('active');
            byId('source').textContent = source;
            byId('source').scrollTo(0, 0);
        };
        tree.append(button);
    }
    tree.firstChild.click();
    byId('viewer').showModal();
}

async function generate(action) {
    if (!form.reportValidity()) return;
    const model = project();
    const buttons = [byId('download'), byId('preview')];
    buttons.forEach(b => b.disabled = true);
    byId('error').textContent = '';
    try {
        const response = await fetch('./' + action, {
            method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(model)
        });
        if (!response.ok) {
            const error = await response.json().catch(() => ({}));
            throw new Error(error.message || '请求失败，请检查登录状态后重试。');
        }
        if (action === 'preview') return preview(await response.json(), model);
        if (!response.headers.get('Content-Type')?.startsWith('application/zip')) {
            throw new Error('下载失败，请重新登录。');
        }
        const link = node('a');
        link.href = URL.createObjectURL(await response.blob());
        link.download = model.artifact + '.zip';
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 30000);
    } catch (err) {
        byId('error').textContent = err.message;
    } finally {
        buttons.forEach(b => b.disabled = false);
    }
}

form.onchange = ({target}) => {
    if (target.name === 'starter') return changeStarter();
    if (target.name === 'template') return changeTemplate();
    if (target.name === 'features' && target.value === 'sauthAdmin' && target.checked) {
        // 首次接入需要系统表，已有表的部署可重新勾选关闭内部建表。
        byId('features').querySelector('input[value="noDdl"]').checked = false;
    }
    if (target.name === 'modules') {
        if (target.checked) extra.add(target.value);
        else extra.delete(target.value);
    }
    if (target.name === 'features' || target.name === 'modules') {
        update();
        if (target.name === 'modules') {
            [...byId('modules').querySelectorAll('input')].find(el => el.value === target.value)?.focus({preventScroll:true});
        }
    }
};
form.oninput = ({target}) => {
    if (target.id === 'packageName') packageEdited = !!target.value;
    if (['artifact', 'group'].includes(target.id) && !packageEdited) {
        byId('packageName').value = [byId('group').value, byId('artifact').value]
            .join('.').toLowerCase().replaceAll('-', '');
    }
    if (target.id) update();
};
form.onsubmit = event => { event.preventDefault(); generate('generate'); };
byId('preview').onclick = () => generate('preview');
byId('close').onclick = () => byId('viewer').close();

fetch('./catalog').then(response => response.json()).then(data => {
    catalog = data;
    byId('version').textContent = `Easy4j ${catalog.version}   /   Spring Boot ${catalog.boot}`;
    byId('starters').replaceChildren(...Object.entries(catalog.starters).map(([id, item], i) => {
        const option = card('starter', id, item.label, item.description, i === 0, true);
        option.title = id;
        return option;
    }));
    changeStarter();
    byId('loading').hidden = true;
    form.hidden = false;
}).catch(() => byId('loading').textContent = '无法加载项目目录，请检查登录状态并刷新页面。');
