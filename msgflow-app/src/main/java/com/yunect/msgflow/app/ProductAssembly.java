package com.yunect.msgflow.app;

import org.yunect.foundation.kernel.module.ModuleGraph;
import java.util.List;
import java.util.Map;

/** Product-specific selection, validated by the business-neutral Foundation graph. */
public final class ProductAssembly {
    private ProductAssembly() { }

    public static List<String> plan(boolean coreEnabled, boolean notificationEnabled, boolean notificationInstalled) {
        return plan(coreEnabled, notificationEnabled, notificationInstalled, false, false);
    }

    public static List<String> plan(boolean coreEnabled, boolean notificationEnabled, boolean notificationInstalled,
                                    boolean workflowEnabled, boolean workflowInstalled) {
        return plan(coreEnabled,notificationEnabled,notificationInstalled,workflowEnabled,workflowInstalled,false,false);
    }
    public static List<String> plan(boolean coreEnabled, boolean notificationEnabled, boolean notificationInstalled,
                                    boolean workflowEnabled, boolean workflowInstalled,boolean imEnabled,boolean imInstalled) {
        if (notificationEnabled && !notificationInstalled) throw new IllegalArgumentException("notification module is not installed");
        if (workflowEnabled && !workflowInstalled) throw new IllegalArgumentException("workflow module is not installed");
        if (imEnabled && !imInstalled) throw new IllegalArgumentException("IM delivery module is not installed");
        return ModuleGraph.resolve(List.of(
                new ModuleGraph.Module("core", 1, true, coreEnabled, Map.of()),
                new ModuleGraph.Module("notification", 1, false, notificationEnabled, Map.of("core", 1)),
                new ModuleGraph.Module("workflow", 1, false, workflowEnabled, Map.of("core", 1)),
                new ModuleGraph.Module("im-delivery", 1, false, imEnabled, Map.of("core", 1))));
    }
}
