import { Empty, Modal, Spin, Tree } from 'antd';
import type { TreeProps } from 'antd';
import type { Row } from './main';

/**
 * 排除自身及整棵子树。服务端在租户写锁内再次校验，防止过期快照引入环路。
 */
export function parentMenus(menus: Row[], current?: string) {
  const parents = new Map(menus.map(m => [m.permissionCode, m.parentCode]));
  return menus.filter(menu => {
    const visited = new Set<string>();
    let code: string | undefined = menu.permissionCode;
    while (code) {
      if (code === current || visited.has(code)) return false;
      visited.add(code);
      code = parents.get(code);
    }
    return true;
  }).map(m => ({value: m.permissionCode, label: m.displayName + ' · ' + m.permissionCode}));
}

/**
 * 排序使用租户完整菜单，忽略资源页的搜索和分页。
 * 将拖放位置转成目标上级与下一兄弟节点，只提交一个移动动作。
 */
export function MenuOrder({menus, busy, close, move}: {
  menus: Row[];
  busy: boolean;
  close: () => void;
  move: (code: string, parentCode?: string, targetCode?: string) => void;
}) {
  const byCode = new Map(menus.map(item => [item.permissionCode, item]));
  const children = new Map<string, Row[]>();
  for (const menu of menus) {
    const parent = byCode.has(menu.parentCode) ? menu.parentCode : '';
    if (!children.has(parent)) children.set(parent, []);
    children.get(parent)!.push(menu);
  }

  /**
   * 递归生成有序树，空根节点不作为可拖动的业务菜单。
   */
  function nodes(parent: string): NonNullable<TreeProps['treeData']> {
    return (children.get(parent) ?? []).map(item => ({
      key: item.permissionCode,
      title: <div className="menu-node"><span>{item.displayName}
        {!Number(item.active) && <small> · 已停用</small>}</span>
        <small>{item.permissionCode}</small></div>,
      children: nodes(item.permissionCode),
    }));
  }
  const drop: TreeProps['onDrop'] = info => {
    const code = String(info.dragNode.key);
    const target = String(info.node.key);
    if (busy || code === target) return;
    if (!info.dropToGap) {
      move(code, target);
      return;
    }
    const parent = byCode.get(target)?.parentCode || undefined;
    const siblings = (children.get(parent || '') ?? []).filter(m => m.permissionCode !== code);
    const index = siblings.findIndex(m => m.permissionCode === target);
    const after = info.dropPosition > Number(info.node.pos.split('-').pop());
    move(code, parent, siblings[index + (after ? 1 : 0)]?.permissionCode);
  };

  return <Modal open centered title="菜单层级与排序" onCancel={close} footer={null} width={620}>
    <p className="muted">上下拖动可排序，向右拖入下级，向左拖回上级。每次移动自动保存。</p>
    <Spin spinning={busy}>
      {menus.length ? <Tree className="menu-tree" blockNode defaultExpandAll draggable={!busy}
        key={JSON.stringify(menus.map(m => [m.permissionCode,m.parentCode]))}
        selectable={false} treeData={nodes('')} onDrop={drop} /> : <Empty description="请先新增菜单资源" />}
    </Spin>
  </Modal>;
}
