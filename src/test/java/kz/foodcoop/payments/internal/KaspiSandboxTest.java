package kz.foodcoop.payments.internal;

import kz.foodcoop.shared.AppProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KaspiSandboxTest {
    @ParameterizedTest
    @ValueSource(strings = {"", "short", "${KASPI_WEBHOOK_SECRET}"})
    void refusesToStartWithoutARealSecret(String secret) {
        var props = new AppProperties(null, null, null, null, new AppProperties.Kaspi(secret, false), null, null, null, false, List.of());
        assertThatThrownBy(() -> new KaspiSandbox(props)).isInstanceOf(IllegalStateException.class);
    }
}
