package kz.foodcoop.pools.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests of the verification plan, section 9.2. */
class ShareCalculatorTest {
    private static BigDecimal n(String s) { return new BigDecimal(s); }

    /** Families join one after another, as in a real pool. */
    private static List<BigDecimal> split(String total, String target, String... quantities) {
        BigDecimal money = n(total), qty = n(target);
        var shares = new ArrayList<BigDecimal>();
        for (String q : quantities) {
            BigDecimal share = ShareCalculator.grossShare(money, qty, n(q));
            shares.add(share);
            money = money.subtract(share);
            qty = qty.subtract(n(q));
        }
        return shares;
    }

    @Test
    @DisplayName("T1 equal split: 50 kg for 15 000, five families of 10 kg")
    void t1() { assertThat(split("15000", "50", "10", "10", "10", "10", "10")).containsOnly(n("3000")).hasSize(5); }

    @Test
    @DisplayName("T2 unequal shares: 20 + 15 + 10 + 5 kg")
    void t2() { assertThat(split("15000", "50", "20", "15", "10", "5")).containsExactly(n("6000"), n("4500"), n("3000"), n("1500")); }

    @Test
    @DisplayName("T4 rounding: 10 000 for three families")
    void t4() {
        var shares = split("10000", "3", "1", "1", "1");
        assertThat(shares).containsExactly(n("3333"), n("3334"), n("3333"));
        assertThat(shares.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("10000");
    }

    @Test
    @DisplayName("T5 social discount: 5 % of 1 500")
    void t5() { assertThat(ShareCalculator.discount(n("1500"), n("5"))).isEqualByComparingTo("75"); }

    @Test
    @DisplayName("T6 a share for more than is left is refused")
    void t6() { assertThatThrownBy(() -> ShareCalculator.grossShare(n("1500"), n("5"), n("6"))).isInstanceOf(IllegalArgumentException.class); }

    @Test
    @DisplayName("NFR-07: 2 000 random pools where families join and leave always add up exactly")
    void randomPools() {
        var random = new Random(42);
        for (int run = 0; run < 2000; run++) {
            BigDecimal target = BigDecimal.valueOf(1 + random.nextInt(500_000), 3);
            BigDecimal total = ShareCalculator.lineTotal(BigDecimal.valueOf(1 + random.nextInt(500_000), 2), target);
            BigDecimal money = total, left = target;
            var joined = new ArrayList<BigDecimal[]>();
            while (left.signum() > 0) {
                if (!joined.isEmpty() && random.nextInt(4) == 0) { // someone leaves
                    var gone = joined.remove(random.nextInt(joined.size()));
                    left = left.add(gone[0]);
                    money = money.add(gone[1]);
                    continue;
                }
                BigDecimal qty = joined.size() > 15 ? left : BigDecimal.valueOf(1 + (long) (random.nextDouble() * left.unscaledValue().longValue()), 3).min(left);
                BigDecimal share = ShareCalculator.grossShare(money, left, qty);
                assertThat(share.signum()).isNotNegative();
                joined.add(new BigDecimal[]{qty, share});
                left = left.subtract(qty);
                money = money.subtract(share);
            }
            assertThat(joined.stream().map(j -> j[1]).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(total);
        }
    }
}
