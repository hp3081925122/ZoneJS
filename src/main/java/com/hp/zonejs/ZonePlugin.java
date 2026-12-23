package com.hp.zonejs;

import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;

public final class ZonePlugin extends KubeJSPlugin {
    static final EventGroup GROUP = EventGroup.of("ZoneEvents");
    private static final EventHandler DEFINITIONS = GROUP.startup("definitions", () -> ZoneDefinitions.class);
    static final EventHandler GENERATED = GROUP.server("structureGenerated", () -> ZoneDefinitions.Generated.class);

    @Override
    public void registerEvents() {
        ZoneSignal.values();
        GROUP.register();
    }

    @Override
    public void initStartup() {
        var definitions = new ZoneDefinitions();
        if (DEFINITIONS.hasListeners()) DEFINITIONS.post(ScriptType.STARTUP, definitions);
        ZoneGeneration.rules = definitions.compile();
    }

    @Override
    public void registerBindings(BindingsEvent bindings) {
        if (bindings.getType() == ScriptType.SERVER) bindings.add("Zones", new Zones());
    }
}
