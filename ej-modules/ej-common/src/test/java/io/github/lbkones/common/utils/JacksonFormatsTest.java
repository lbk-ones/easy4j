package io.github.lbkones.common.utils;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.xml.ExampleEntity;
import io.github.lbkones.common.utils.xml.JacksonXmlUtil;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 从公共入口验证 Jackson 3 的 JSON、XML 和树模型，避免依赖应用自动配置。
 */
class JacksonFormatsTest {

    /**
     * 验证泛型、集合和空属性策略独立。嵌套文本字节与直接写入的 UTF-8 内容必须一致。
     */
    @Test
    void handlesCollectionsAndNullPolicies() {
        var values = JacksonUtil.toObject("{\"rows\":[\"中文\",\"\"]}",
                new TypeReference<Map<String, List<byte[]>>>() {});
        assertArrayEquals("中文".getBytes(StandardCharsets.UTF_8), values.get("rows").get(0));
        assertEquals(0, values.get("rows").get(1).length);
        assertEquals("{\"rows\":[\"中文\",\"\"]}", JacksonUtil.toJson(values));
        var nullable = JacksonUtil.toMap("{\"id\":null}", String.class, Long.class);
        assertEquals("{}", JacksonUtil.toJson(nullable));
        assertEquals("{\"id\":null}", JacksonUtil.toJsonContainNull(nullable));
        assertEquals("{}", JacksonUtil.toJson(nullable));
        assertEquals(List.of(2, 2, 1), JacksonUtil.toList("[2,2,1]", Integer.class));
        assertEquals(Set.of(1, 2), JacksonUtil.toSet("[2,2,1]", Integer.class));
        assertEquals(LocalTime.of(5, 6, 7), JacksonUtil.readValue(
                JacksonUtil.toBytes(LocalTime.of(5, 6, 7)), LocalTime.class));
        assertEquals("\"2024-02-29 12:00:00\"", JacksonUtil.toJson(LocalDateTime.of(2024, 2, 29, 12, 0)));
    }

    /**
     * JSON 判定必须拒绝空白、语法错误和多个根值。缺失路径与错误的节点类型应可区分。
     */
    @Test
    void distinguishesMissingNodesFromInvalidInput() {
        assertTrue(JacksonUtil.isValidJson("null"));
        assertFalse(JacksonUtil.isValidJson(null));
        assertFalse(JacksonUtil.isValidJson(" "));
        assertFalse(JacksonUtil.isValidJson("{}{}"));
        assertFalse(JacksonUtil.isValidJson("["));
        assertNull(JacksonUtil.getValue("{\"user\":{}}", "user.id"));
        assertNull(JacksonUtil.getValue("{\"user\":null}", "user.id"));
        assertEquals("42", JacksonUtil.getValue("{\"user\":{\"id\":42}}", "user.id"));
        assertThrows(JacksonException.class, () -> JacksonUtil.parseArray("{}"));
        assertThrows(JacksonException.class, () -> JacksonUtil.parseObject("[1]"));
        assertEquals("{\"note\":null}", JacksonUtil.compress(JacksonUtil.prettyPrint("{\"note\":null}")));
        assertEquals("invalid", JacksonUtil.compress("invalid"));
    }

    /**
     * XML 使用 Jackson 3 注解保留根名、属性、列表包装和日期。非法文档必须明确失败。
     */
    @Test
    void mapsXmlAttributesCollectionsAndTime() {
        var input = new ExampleEntity();
        input.setId("X1");
        input.setOrdTxt("A & B");
        input.setEndDate(LocalDate.of(2024, 2, 29));
        var item = new ExampleEntity.OrderItem();
        item.setAmount(3);
        input.setOrderItemList(List.of(item));
        String xml = JacksonXmlUtil.toXml(input);
        assertTrue(xml.contains("<Msg msgId=\"X1\">"), xml);
        assertTrue(xml.contains("<ITEMS><ITEM>"), xml);
        assertTrue(xml.contains("<END_DATE>2024-02-29</END_DATE>"), xml);
        var result = JacksonXmlUtil.parseXmlToObject(xml, ExampleEntity.class);
        assertEquals(input.getId(), result.getId());
        assertEquals(input.getOrdTxt(), result.getOrdTxt());
        assertEquals(input.getEndDate(), result.getEndDate());
        assertEquals(3, result.getOrderItemList().get(0).getAmount());
        var map = JacksonXmlUtil.parseXmlToObject("<Msg><code>OK</code></Msg>",
                new TypeReference<Map<String, String>>() {});
        assertEquals("OK", map.get("code"));
        assertThrows(JacksonException.class, () -> JacksonXmlUtil.parseXmlToObject("<Msg>", ExampleEntity.class));
    }
}
