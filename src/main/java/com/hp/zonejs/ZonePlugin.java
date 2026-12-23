package com.hp.zonejs;

import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;

public final class ZonePlugin implements KubeJSPlugin {
    static final EventGroup GROUP = EventGroup.of("ZoneEvents");
    private static final EventHandler DEFINITIONS = GROUP.startup("definitions", () -> ZoneDefinitions.class);
    static final EventHandler GENERATED = GROUP.server("structureGenerated", () -> ZoneDefinitions.Generated.class);

    @Override
    public void registerEvents(EventGroupRegistry registry) {
        ZoneSignal.values();
        registry.register(GROUP);
    }

    @Override
    public void initStartup() {
        var definitions = new ZoneDefinitions();
        if (DEFINITIONS.hasListeners()) DEFINITIONS.post(definitions);
        ZoneGeneration.rules = definitions.compile();
    }

    @Override
    public void registerBindings(BindingRegistry bindings) {
        if (bindings.type() == ScriptType.SERVER) bindings.add("Zones", new Zones());
    }
}
