package com.yunect.msgflow.app;

import org.yunect.foundation.kernel.module.ModuleGraph;
import java.util.List;
import java.util.Map;

/** Product-specific selection, validated by the business-neutral Foundation graph. */
public final class ProductAssembly {
    private ProductAssembly() { }

    public static List<String> plan(boolean coreEnabled, boolean notificationEnabled, boolean notificationInstalled) {
        if (notificationEnabled && !notificationInstalled) throw new IllegalArgumentException("notification module is not installed");
        return ModuleGraph.resolve(List.of(
                new ModuleGraph.Module("core", 1, true, coreEnabled, Map.of()),
                new ModuleGraph.Module("notification", 1, false, notificationEnabled, Map.of("core", 1))));
    }
}
