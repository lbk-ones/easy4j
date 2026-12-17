# EasyExcelUtils

用 `EasyExcelUtils` 调用下列静态方法。读取时指定工作表 `sheetName`、跳过的表头行数 `headRowNumber`、批大小 `batchSize` 和行类型 `Class<T>`。结果按批收集到 `List<List<T>> recordList`。

```java
EasyExcelUtils.readExcelDataFromInputStream(inputStream, sheetName, recordList, headRowNumber, batchSize, tClass);
EasyExcelUtils.readExcelDataFromFilePath(filePath, sheetName, recordList, headRowNumber, batchSize, tClass);
```

下载和导出的 `response` 均为 `HttpServletResponse`。

| 场景 | 方法 |
| --- | --- |
| 下载模板 | `downloadExcelFromPath(response, fileNameStr, templateClassPath)`，类路径如 `xlsxtemplate/UserImportTemplate.xlsx` |
| 填充模板 | `exportByTemplate(response, templatePath, fillObject)` |
| 单表 | `exportByDomain(response, fileNameStr, sheetName, aclass, collection, autoColumnWidth)` |
| 多表 | `exportMultiSheetByDomain(response, fileNameStr, sheetDatas, autoColumnWidth)`，`List<SheetData<?>>` 指定各表名、行类型和数据 |

自动列宽为估算值。精确控制时将 `autoColumnWidth` 设为 `false`，在模型中指定列宽。
