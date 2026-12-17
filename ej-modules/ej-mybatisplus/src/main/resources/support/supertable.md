# Vue3 Arco SuperTable 组件文档

适用于 Vue 3.x（Composition API）和 Arco Design Vue 2.x。`config` 定义列、搜索、分页、表单、操作与本地偏好。高级控件可用插槽或子表格。

### 快速开始

```bash
npm install arco-vue3-supertable
```

在入口注册组件、图标和样式。只在局部使用时，在页面中导入 `SuperTable` 及样式即可。

```javascript
   import { createApp } from 'vue'
   import './style.css'
   import App from './App.vue'
   import ArcoVue from '@arco-design/web-vue';
   import Supertable from 'arco-vue3-supertable';
   import ArcoVueIcon from '@arco-design/web-vue/es/icon';
   import '@arco-design/web-vue/dist/arco.css';
   import "arco-vue3-supertable/dist/arco-vue3-supertable.css";
   const app = createApp(App);
   Supertable.install(app)
   app.use(ArcoVue);
   app.use(ArcoVueIcon);
   app.mount('#app');
```

下面以用户列表演示前端分页。编辑和删除回调按业务实现。

```vue
   <script setup>
    import { reactive, ref } from 'vue';
    const tableData = ref([]);
    const loading = ref(false);
    const selectedKeys = ref([]);
    const config = reactive({
      uniqueId: 'user-table-v1',
      enableLocalStorage: true,
      paginationType: 'frontend',
      rowKey: 'id',
      columns: [
        { title: 'ID', dataIndex: 'id', width: 80 },
        { title: '姓名', dataIndex: 'name', width: 150, form: { type: 'input', required: true } },
        { title: '角色', dataIndex: 'role', form: { type: 'select',
          options: [{label: '管理员', value: 'admin'}, {label: '用户', value: 'user'}] } }
      ],
      searchFields: [
        { title: '姓名', dataIndex: 'name', type: 'input' }
      ],
      actions: [
        { key: 'edit', label: '编辑' }, // 自动关联 form
        { key: 'delete', label: '删除', type: 'confirm', status: 'danger' }
      ],
      handleFormSubmit: async ({ mode, data, record }) => {
        if (mode === 'create') tableData.value.push({ ...data, id: Date.now() });
        else Object.assign(record, data);
      },
      executeAction: async (action, records) => {
        if (action.key !== 'delete') return;
        const ids = new Set(records.map(row => row.id));
        tableData.value = tableData.value.filter(row => !ids.has(row.id));
      }
    });
    </script>
    <template>
     <SuperTable :config="config" v-model:data="tableData"
       v-model:loading="loading" v-model:selectedKeys="selectedKeys" />
    </template>
```

## 2. config 配置详解

### 2.1 基础外观与交互 (UI/UX)

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `cnDesc` | `String` | `'超级表格'` | 表格左上角的标题描述 |
| `tableSize` | `String` | `'small'` | 表格密度: `'mini' \| 'small' \| 'medium' \| 'large'` |
| `rowKey` | `String` | `'key'` | 行数据的唯一主键字段名（如 `id`） |
| `bordered` | `Boolean \| Object` | `{ cell: true }` | 边框配置，`true` 为外框，`{ cell: true }` 为全边框 |
| `stripe` | `Boolean` | `false` | 是否开启斑马纹 |
| `hoverable` | `Boolean` | `true` | 是否开启鼠标悬停效果 |
| `columnResizable` | `Boolean` | `true` | 是否允许拖拽调整列宽 |
| `showHeader` | `Boolean` | `true` | 是否显示表头 |
| `selection` | `Boolean` | `true` | 是否显示多选列（复选框） |
| `showColumnConfig` | `Boolean` | `true` | 是否显示右上角的列设置按钮 |
| `scroll` | `Object` | `{ x: 1200, y: 'auto' }` | 滚动区域配置，如 `{ x: '100%', y: 400 }` |
| `contextMenuEnabled` | `Boolean` | `true` | 是否启用表格行右键菜单功能 |
| `showSearchBar` | `Boolean` | `false` | 是否直接显示搜索条件,true代表直接显示搜索条件（移除掉搜索按钮和关闭按钮）,false代表点击搜索按钮才显示 |
| `tableDisabled` | `Boolean` | `false` | 是否禁用表格操作（禁用所有操作按钮） |
### 2.2 表单与弹窗配置 (Form & Modal)

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `showForm` | `Boolean` | `true` | 是否启用内置的新增/编辑表单弹窗 |
| `modalWidth` | `Number` | `1000` | 表单弹窗的宽度 (px) |
| `formLayout` | `String` | `'horizontal'` | 表单布局: `'horizontal' \| 'vertical' \| 'inline'` |
| `formColumns` | `Number` | `4` | 表单每行显示的列数 |
| `formColGap` | `Number` | `10` | 表单列间距 (px) |
| `formRowGap` | `Number` | `10` | 表单行间距 (px) |

### 2.3 分页与数据 API (Pagination & API)

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `paginationType` | `String` | `'frontend'` | 分页模式: `'frontend'` (前端) \| `'backend'` (后端) |
| `pageSize` | `Number` | `10` | 每页显示条数 |
| `pageSizeOptions` | `Array` | `[5, 10, 20, 50]` | 分页条数下拉选项 |
| `pageApiUrl` | `String` | `''` | 后端分页列表数据的 API 地址 |
| `formAddApiUrl` | `String` | `''` | 新增数据的 API 地址 |
| `formUpdateApiUrl` | `String` | `''` | 更新数据的 API 地址 |
| `formDeleteApiUrl` | `String` | `''` | 删除数据的 API 地址 |
| `tablePaginationAttrs`| `Object` | `{'hide-on-single-page': true}` | 透传给 Arco Pagination 组件的属性 |

### 2.4 样式定制 (Custom Style)

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `hoverColor` | `String` | `'#eef5f8'` | 行悬停背景颜色 |
| `hoverFontColor` | `String` | `''` | 行悬停字体颜色 |
| `headerBgColor` | `String` | `'#eef5f8'` | 表头背景颜色 |
| `headerFontColor` | `String` | `''` | 表头字体颜色 |
| `tableAttrs` | `Object` | `{}` | 透传给 Arco Table 组件的其他属性 |

### 2.5 本地存储配置 (Storage)

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `enableLocalStorage` | `Boolean` | `false` | 是否开启列配置（顺序、宽度、显隐）的本地存储 |
| `uniqueId` | `String` | `''` | **必填**（开启存储时），表格的全局唯一标识 |
| `userCode` | `String` | `''` | 可选，用户标识，用于区分不同用户的配置 |

### 2.6 列配置 (columns)

`columns` 数组中的每个对象代表一列，同时定义了该字段在**表格**和**表单**中的行为。

#### 基础配置

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `title` | `String` | - | 列标题 |
| `dataIndex` | `String` | - | 数据字段名 |
| `width` | `Number` | - | 列宽 |
| `visible` | `Boolean` | `true` | 默认是否显示 |
| `fixed` | `String` | - | 固定列 `'left' \| 'right'` |
| `align` | `String` | `'left'` | 对齐方式 `'left' \| 'right' \| 'center'` |
| `ellipsis` | `Boolean` | - | 超出省略 |
| `sortable` | `Object` | - | 排序配置，如 `{ compare: (a, b) => ... }` |
| `slotName` | `String` | - | 自定义单元格插槽名（可选） |
| `statusMap` | `Object` | - | 状态映射配置，仅当 `slotName` 为 `'status-cell'` 时生效 |
| `form` | `Object` | - | 表单配置对象（见下表） |

#### 表单配置 (columns[].form)

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `type` | `String` | `'input'` | 控件类型：`'input'`, `'select'`, `'number'`, `'date'`, `'radio'`, `'switch'`, `'textarea'`, `'slot'`, `'table'` |
| `slotName` | `String` | - | 自定义表单项插槽名 （当 `type` 为 `'slot'` 时必填） |
| `creatable` | `Boolean` | `true` | 新增时是否显示 |
| `editable` | `Boolean` | `true` | 编辑时是否显示 |
| `required` | `Boolean` | `false` | 是否必填 |
| `placeholder` | `String` | - | 占位符 |
| `enterNext` | `String` | - | 回车后跳转到的下一个字段名 |
| `oneRow` | `Boolean` | `false` | 表单是否独占一行 |
| `columns` | `Number` | `0` | 表单项所占列数，`0` 代表不生效 |
| `defaultValue` | `*` | - | 默认值 |
| `disabled` | `Boolean \| Function` | - | 是否禁用，支持函数 `(formData, field) => boolean` |
| `validator` | `Function` | - | 自定义校验函数 `(value, field, mode) => string` |
| `options` | `Array \| Function` | - | 选项数组（用于 `select`, `radio`, `checkbox`） |
| `tableConfig` | `Object` | - | 子表格配置（当 `type` 为 `'table'` 时生效），结构同根配置 |
| `enterFunction` | `Function` | - | 回车后触发的函数 `(field, formData) => void` |
| `attrs` | `Object` | `{}` | 透传给 Arco 组件的属性或事件 |

只有配置 `form` 的字段才进入弹窗。校验函数返回空串表示通过。

```javascript
columns: [{
  title: '姓名', dataIndex: 'name', fixed: 'left', width: 160,
  sortable: { compare: (a, b) => a.localeCompare(b) },
  form: { type: 'input', required: true, enterNext: 'age',
    disabled: data => data.status === 'inactive',
    validator: value => value ? '' : '请输入姓名' }
}]
```

预留插槽 `status-cell` 可使用 `statusMap` 按状态映射 `label` 和 `color`。

### 2.7 搜索配置 (searchFields)

`searchFields` 定义表格顶部的搜索栏。

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `title` | `String` | - | 搜索项标题 |
| `dataIndex` | `String` | - | 对应字段名 |
| `type` | `String` | `'input'` | 类型：`'input'`, `'select'`, `'date'`, `'date-range'`, `'number'`, `'slot'` |
| `slotName` | `String` | - | 自定义搜索插槽名（当 `type` 为 `'slot'` 时必填） |
| `placeholder` | `String` | - | 占位符 |
| `attrs` | `Object` | `{}` | 透传给 Arco 组件的属性或事件 |
| `options` | `Array \| Function` | - | 选项数组（用于 `select`, `radio`, `checkbox`） |

```javascript
searchFields: [{ title: '状态', dataIndex: 'status', type: 'select',
  options: () => [{ label: '启用', value: 1 }, { label: '禁用', value: 0 }] }]
```

### 2.8 操作按钮 (actions)

`actions` 定义表格左上角的操作按钮。

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `key` | `String` | - | 按钮唯一标识 |
| `label` | `String` | - | 按钮文本 |
| `status` | `String` | - | 按钮状态：`'danger'`, `'warning'`, `'success'`, `'normal'` |
| `icon` | `String` | - | 按钮图标（暂未生效） |
| `type` | `String` | `'secondary'` | 按钮类型：`'primary'`, `'secondary'`, `'dashed'`, `'outline'`, `'text'`。`'confirm'` 等同于 `'outline'` 但带确认框 |
| `confirmMessage` | `String` | - | 二次确认提示语（当 `type` 为 `'confirm'` 时生效） |
| `disabled` | `Boolean \| Function` | `false` | 是否禁用 |
| `isFetchData` | `Boolean` | `true` | 操作完成后是否刷新表格 |
| `needSelect` | `Boolean` | `true` | 是否需要选中行才能操作 |
| `isClearSelect` | `Boolean` | `true` | 操作完成后是否清除选中状态 |
| `apiUrl` | `String` | - | 接口地址（仅在回调中使用） |
| `params` | `Function` | - | 参数处理函数 `(records) => object` |
| `attrs` | `Object` | `{}` | 透传给 Arco 组件的属性或事件 |

```javascript
actions: [{ key: 'delete', label: '删除', type: 'confirm', status: 'danger',
  confirmMessage: '确定删除？', params: records => ({ ids: records.map(row => row.id) }) }]
```

## 3. 插槽使用指南

### 3.1 单元格插槽 (Table Cell)

在 `columns` 中指定 `slotName`，自定义单元格渲染。

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `record` | `Object` | - | 当前行数据 |
| `column` | `Object` | - | 当前列配置 |
| `rowIndex` | `Number` | - | 当前行索引 |

```html
<!-- 配置 -->
columns: [{ title: '状态', dataIndex: 'status', slotName: 'status-cell' }]

<!-- 模板 -->
<template #status-cell="{ record }">
  <a-tag :color="record.status === 1 ? 'green' : 'red'">
    {{ record.status === 1 ? '启用' : '禁用' }}
  </a-tag>
</template>
```

### 3.2 表单项插槽 (Form Item)

在 `columns[].form` 中指定 `type: 'slot'` 和 `slotName`，自定义表单输入控件。

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `domRef` | `Function` | - | 用于绑定元素引用的函数 |
| `field` | `Object` | - | 当前表单项配置 |
| `formData` | `Object` | - | 表单数据对象 |
| `disabled` | `Boolean` | - | 当前是否禁用 |
| `attrs` | `Object` | - | 透传属性 |
| `handleEnter` | `Function` | - | 处理回车事件的函数 |

```html
<!-- 配置 -->
form: { type: 'slot', slotName: 'phone-input', required: true }

<!-- 模板 -->
<template
  #phone-input="{ domRef,field,formData,disabled,attrs,handleEnter }"
>
  <!-- 注意要绑定enter事件用来聚焦到下一个控件 -->
  <a-space :size="8">
    <a-input
      :ref="(ref) => domRef(ref)"
      v-model="formData[field.dataIndex]"
      v-bind="attrs"
      :disabled="disabled"
      :placeholder="field.form.placeholder"
      @keydown.enter="handleEnter"
    />
    <a-button>+</a-button>
  </a-space>
</template>
```

### 3.3 搜索栏插槽 (Search Item)

在 `searchFields` 中指定 `type: 'slot'` 和 `slotName`。

| 参数 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `field` | `Object` | - | 当前搜索项配置 |
| `state` | `Object` | - | 包含 `searchValues` 的状态对象 |
| `config` | `Object` | - | 全局配置对象 |
| `handleSearch` | `Function` | - | 触发搜索的方法 |

```html
<!-- 配置 -->
searchFields: [{ dataIndex: 'custom', type: 'slot', slotName: 'custom-search' }]

<!-- 模板 -->
<template #custom-search="{ field, state, config, handleSearch }">
  <a-input-search
    v-model="state.searchValues[field.dataIndex]"
    :placeholder="field.placeholder || `搜索${field.title}`"
    allow-clear
    :size="config.tableSize || 'small'"
    @search="handleSearch"
    v-bind="field.attrs || {}"
    v-on="field.attrs || {}"
  />
</template>
```

### 工具栏与表格上下方

`actions-left` 和 `actions-right` 都接收按钮尺寸 `size`。`table-top` 和 `table-bottom` 无作用域参数。

```html
<template #actions-left="{ size }">
  <a-button :size="size">自定义操作</a-button>
</template>
<template #table-top>
  <a-alert>这是一个表格上方插槽示例</a-alert>
</template>
<template #table-bottom>
  <a-alert>这是一个表格下方插槽示例</a-alert>
</template>
```

## 4. 高级功能说明

### 4.1 数据交互回调

- `pageFetchData(url, params)` 负责后端分页。`params` 包含 `pageNo`、`pageSize` 和 `searchValues`，返回解析为 `{ records, total }` 的 Promise。
- `handleFormSubmit({ config, mode, data, record })` 保存表单。`mode` 为 `create` 或 `edit`，成功后刷新。
- `executeAction(action, records, params)` 处理操作，参数依次是按钮配置、选中行和自定义参数。`apiUrl` 需在回调中自行调用。

### 4.2 本地持久化 (LocalStorage)

开启 `enableLocalStorage` 并设置 `uniqueId` 后，记录列显隐、顺序、宽度、固定和溢出提示。优先级为最新本地配置 > 初始本地配置 > 代码默认配置。可在列配置弹窗重置。
