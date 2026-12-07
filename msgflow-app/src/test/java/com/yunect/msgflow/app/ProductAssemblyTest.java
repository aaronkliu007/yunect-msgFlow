package com.yunect.msgflow.app;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ProductAssemblyTest {
    @Test void coreIsAlwaysPresentAndOptionalFeatureCanBeDisabled() {
        assertEquals(List.of("core"), ProductAssembly.plan(true, false, false));
    }
    @Test void installedAndEnabledNotificationDependsOnCore() {
        assertEquals(List.of("core", "notification"), ProductAssembly.plan(true, true, true));
    }
    @Test void cannotDisableCoreOrEnableAbsentFeature() {
        assertThrows(IllegalArgumentException.class, () -> ProductAssembly.plan(false, false, false));
        assertThrows(IllegalArgumentException.class, () -> ProductAssembly.plan(true, true, false));
    }
    @Test void optionalWorkflowMustBeInstalledAndDependsOnCore() {
        assertEquals(List.of("core", "workflow"), ProductAssembly.plan(true, false, false, true, true));
        assertThrows(IllegalArgumentException.class, () -> ProductAssembly.plan(true, false, false, true, false));
        assertThrows(IllegalArgumentException.class, () -> ProductAssembly.plan(false, false, false, true, true));
    }
    @Test void optionalImDeliveryMustBeInstalledAndDependsOnCore() {
        assertEquals(List.of("core","im-delivery"),ProductAssembly.plan(true,false,false,false,false,true,true));
        assertThrows(IllegalArgumentException.class,()->ProductAssembly.plan(true,false,false,false,false,true,false));
    }
}
