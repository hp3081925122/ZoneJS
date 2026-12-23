package com.hp.zonejs;

import dev.latvian.mods.kubejs.event.EventExit;
import dev.latvian.mods.kubejs.event.EventHandlerContainer;
import dev.latvian.mods.kubejs.event.Extra;
import dev.latvian.mods.kubejs.event.EventHandler;
import com.mojang.logging.LogUtils;
import dev.latvian.mods.kubejs.script.ScriptType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

enum ZoneSignal {
    TIMER("timer"), EXPIRED("expired"),
    BLOCK_BREAK("blockBreak"), BLOCK_PLACE("blockPlace"), BLOCK_INTERACT("blockInteract"), ENTITY_INTERACT("entityInteract"),
    COLLISION_START("zoneCollisionStart"), COLLISION_END("zoneCollisionEnd"),
    BEFORE_ENTER("beforePlayerEnter"), BEFORE_LEAVE("beforePlayerLeave"),
    CREATED("created"), LOADED("loaded"), UNLOADED("unloaded"), REMOVED("removed"),
    ACTIVATED("activated"), DEACTIVATED("deactivated"), CHANGED("changed"),
    PLAYER_ENTER("playerEnter"), PLAYER_LEAVE("playerLeave"), PLAYER_STAY("playerStay"),
    FIRST_ENTER("playerFirstEnter"), DISCOVERED("firstDiscovered"),
    OCCUPIED("occupied"), EMPTY("empty"),
    LOGIN("playerLogin"), LOGOUT("playerLogout"), RESPAWN("playerRespawn"),
    PLAYER_DEATH("playerDeath"), ENTITY_DEATH("entityDeath"),
    ENTITY_ENTER("entityEnter"), ENTITY_LEAVE("entityLeave"), ENTITY_STAY("entityStay");

    private final EventHandler handler;

    ZoneSignal(String name) {
        handler = ZonePlugin.GROUP.server(name, () -> ZoneEvent.class).extra(Extra.STRING);
        if (name.startsWith("before") || name.startsWith("block") || name.equals("entityInteract")) handler.hasResult();
    }

    boolean listening() { return handler.hasListeners(); }

    void post(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count) {
        if (!listening()) return;
        canceled(new ZoneEvent(level, zone, entity, ticks, reason, count));
    }

    boolean canceled(ZoneEvent event) {
        var zone = event.zone;
        if (handler.post(ScriptType.SERVER, zone.getId(), event).interruptFalse()) return true;
        // 普通监听和编号监听已由上面的派发执行，标签只执行匹配的单个监听，避免重复调用全局监听。
        return zone.hasTags() && (postTags(ScriptType.SERVER, event) || postTags(ScriptType.STARTUP, event));
    }

    private boolean postTags(ScriptType type, ZoneEvent event) {
        boolean[] canceled = {false};
        handler.forEachListener(type, listener -> {
            if (!canceled[0] && listener.extraId instanceof String key && key.startsWith("#") && !key.equals(event.zone.getId())
                    && event.zone.hasTag(key.substring(1))) {
                var single = new EventHandlerContainer(key, listener.handler, listener.source, listener.line);
                try {
                    single.handle(event, (scriptEvent, entry, error) -> {
                        LogUtils.getLogger().error("ZoneJS listener failed at {}:{}", entry.source, entry.line, error);
                        return null;
                    });
                } catch (EventExit error) {
                    canceled[0] = error.result.interruptFalse();
                }
            }
        });
        return canceled[0];
    }
}
