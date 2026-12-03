// fitora-domain-fashion/src/test/java/vn/fitora/fashion/stylist/GenderOverrideTest.java
package vn.fitora.fashion.stylist;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.fitora.fashion.catalog.Gender;

class GenderOverrideTest {

    private static GenderOverride.Decision of(Gender profile, String... messages) {
        return GenderOverride.resolve(List.of(messages), profile);
    }

    @Test
    void selfWearingOtherGenderDropsFilter() {
        for (String s : List.of("Mình mặc đồ nam được, phối giúp mình", "đồ nam cũng được", "mình thích form nam")) {
            assertThat(of(Gender.FEMALE, s)).as(s).isEqualTo(new GenderOverride.Decision(null, false));
        }
    }

    @Test
    void unisexDropsFilter() {
        assertThat(of(Gender.FEMALE, "cho mình đồ unisex")).isEqualTo(new GenderOverride.Decision(null, false));
    }

    @Test
    void buyingForOthersUsesRecipientGender() {
        assertThat(of(Gender.FEMALE, "Phối đồ đi tiệc cho chồng mình"))
                .isEqualTo(new GenderOverride.Decision(Gender.MALE, true));
        assertThat(of(Gender.MALE, "tặng em gái một set đi chơi"))
                .isEqualTo(new GenderOverride.Decision(Gender.FEMALE, true));
    }

    @Test
    void ordinaryMessagesKeepProfile() {
        for (String s : List.of("Phối cho mình bộ đi làm", "phối cho ba món", "đi chơi với chồng",
                "mua cho ba mẹ", "mình mặc đồ nữ")) {
            assertThat(of(Gender.FEMALE, s)).as(s).isEqualTo(new GenderOverride.Decision(Gender.FEMALE, false));
        }
    }

    @Test
    void usesHistoryAndLatestWins() {
        assertThat(of(Gender.FEMALE, "phối cho chồng", "đổi sang áo khác"))
                .isEqualTo(new GenderOverride.Decision(Gender.MALE, true));
        assertThat(of(Gender.FEMALE, "phối cho chồng", "mình mặc đồ nam được"))
                .isEqualTo(new GenderOverride.Decision(null, false));
    }
}