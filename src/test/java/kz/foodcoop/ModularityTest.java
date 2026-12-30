package kz.foodcoop;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/** Fails if a module uses internal classes of another module or if modules depend on each other in a circle (AD-1). */
class ModularityTest {
    @Test
    void moduleBoundaries() {
        ApplicationModules.of(FoodCoopApplication.class).verify();
    }
}
