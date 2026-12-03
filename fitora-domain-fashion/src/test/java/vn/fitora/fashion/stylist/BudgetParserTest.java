// fitora-domain-fashion/src/test/java/vn/fitora/fashion/stylist/BudgetParserTest.java
package vn.fitora.fashion.stylist;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class BudgetParserTest {

    private static void check(String message, long expected) {
        assertThat(BudgetParser.parse(message)).as(message).isEqualTo(expected);
    }

    @Test
    void readsDigits() {
        check("dưới 800k", 800_000);
        check("ngân sách 800 nghìn", 800_000);
        check("tối đa 1 triệu", 1_000_000);
        check("tầm 1tr2", 1_200_000);
        check("ngân sách khoảng 1.5 triệu", 1_500_000);
        check("dưới 800.000đ.", 800_000);
        check("dưới 1 triệu 200k", 1_200_000);
        check("dưới 1 triệu 2 món", 1_000_000);
    }

    @Test
    void readsWords() {
        check("dưới tám trăm", 800_000);
        check("Dưới tám trăm ngàn", 800_000);
        check("tầm tám trăm rưỡi", 850_000);
        check("tám trăm thì hơi ít, tối đa một triệu", 1_000_000);
        check("tối đa một triệu hai", 1_200_000);
        check("dưới triệu rưỡi", 1_500_000);
        check("ngân sách một triệu hai trăm", 1_200_000);
    }

    @Test
    void ignoresNonMoney() {
        for (String s : List.of("mình cao một mét sáu", "tầm một mét sáu", "tầm 25 tuổi",
                "dưới 50 kg", "áo 800k đẹp không", "đi tiệc tối")) {
            assertThat(BudgetParser.parse(s)).as(s).isNull();
        }
    }

    @Test
    void usesLatestBudgetFromHistory() {
        assertThat(BudgetParser.resolve(List.of("dưới 800k", "đổi sang váy khác"))).isEqualTo(800_000);
        assertThat(BudgetParser.resolve(List.of("dưới 800k", "tối đa 1 triệu"))).isEqualTo(1_000_000);
    }

    @Test
    void clearsBudget() {
        assertThat(BudgetParser.resolve(List.of("dưới 800k", "không giới hạn ngân sách nữa"))).isNull();
    }
}