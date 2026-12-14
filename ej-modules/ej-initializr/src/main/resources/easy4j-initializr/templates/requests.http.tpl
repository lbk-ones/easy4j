@base = http://localhost:{{port}}/api/notes

### 新建
POST {{base}}
Content-Type: application/json

{"content":"Hello Easy4j"}

> {%
    client.global.set("noteId", response.body.data.id);
%}

### 修改
PUT {{base}}/{{noteId}}
Content-Type: application/json

{"content":"Updated"}

### 详情
GET {{base}}/{{noteId}}

### 分页
POST {{base}}/page
Content-Type: application/json

{"pageNo":1,"pageSize":10}

### 删除
DELETE {{base}}/{{noteId}}
