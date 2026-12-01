// fitora-domain-fashion/src/test/java/vn/fitora/fashion/stylist/MiniJsonTest.java
package vn.fitora.fashion.stylist;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MiniJsonTest {

    @Test
    void parsesNestedObjectsAndArrays() {
        Object v = MiniJson.parse("{\"a\":[1,2.5,true,null],\"b\":{\"c\":\"x\"}}");

        Map<?, ?> root = (Map<?, ?>) v;
        assertThat(root.get("a")).isEqualTo(java.util.Arrays.asList(1.0, 2.5, true, null));
        assertThat(((Map<?, ?>) root.get("b")).get("c")).isEqualTo("x");
    }

    @Test
    void parsesEscapesAndUnicode() {
        Object v = MiniJson.parse("{\"t\":\"dòng1\\ndòng2 \\\"q\\\" \\u00e1o\"}");

        assertThat(((Map<?, ?>) v).get("t")).isEqualTo("dòng1\ndòng2 \"q\" áo");
    }

    @Test
    void parsesEmptyContainersAndWhitespace() {
        assertThat((Map<?, ?>) MiniJson.parse("  { }  ")).isEmpty();
        assertThat((List<?>) MiniJson.parse("[ ]")).isEmpty();
    }

    @Test
    void rejectsBrokenInput() {
        for (String bad : List.of("", "{", "{\"a\":}", "{\"a\":1,}", "[1 2]", "{\"a\":\"x}", "{} extra", "{'a':1}")) {
            assertThatThrownBy(() -> MiniJson.parse(bad))
                    .as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}