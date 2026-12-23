package com.hp.zonejs;

import net.minecraft.server.permissions.Permissions;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = "zonejs")
public final class ZoneEditor {
    private static final Map<UUID, ZoneEditor> SESSIONS = new HashMap<>();
    private static final int DURATION = 400;
    private final String dimension;
    private BlockPos first, second;
    private boolean wand;
    private ZonePreview preview;
    private boolean scripted;
    private String watching;
    private int remaining;

    ZoneEditor(String dimension) { this.dimension = dimension; }

    static ZoneEditor get(ServerPlayer player) {
        String dimension = player.level().dimension().identifier().toString();
        var editor = SESSIONS.get(player.getUUID());
        if (editor == null || !editor.dimension.equals(dimension)) {
            editor = new ZoneEditor(dimension);
            SESSIONS.put(player.getUUID(), editor);
        }
        return editor;
    }

    boolean toggleWand() { return wand = !wand; }

    static ZoneEditor current(ServerPlayer player) {
        var editor = SESSIONS.get(player.getUUID());
        return editor != null && editor.dimension.equals(player.level().dimension().identifier().toString()) ? editor : null;
    }

    void select(BlockPos pos, boolean firstPoint) {
        if (firstPoint) first = pos.immutable();
        else second = pos.immutable();
    }

    Bounds selection() {
        if (first == null || second == null) return null;
        return Bounds.between(first.getX(), first.getY(), first.getZ(), second.getX(), second.getY(), second.getZ());
    }

    void point(ServerPlayer player, BlockPos pos, boolean firstPoint) {
        select(pos, firstPoint);
        player.sendSystemMessage(Component.translatable("zonejs.command.point", firstPoint ? 1 : 2,
                pos.getX(), pos.getY(), pos.getZ()));
        var box = selection();
        if (box == null) box = new Bounds(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ());
        display(player, null, new ZonePreview(dimension, ZonePreview.SELECTION, List.of(box)));
    }

    boolean display(ServerPlayer player, String uuid, ZonePreview packet) {
        if (!player.connection.hasChannel(ZonePreview.TYPE)) return false;
        scripted = false;
        watching = uuid;
        remaining = DURATION;
        preview = packet;
        packet.send(player);
        return true;
    }

    boolean showFromScript(ServerPlayer player, Zone zone) {
        if (!display(player, zone.getUuid(), ZonePreview.of(zone))) return false;
        scripted = true;
        return true;
    }

    void hide(ServerPlayer player) {
        if (preview != null && player.connection.hasChannel(ZonePreview.TYPE)) {
            new ZonePreview(dimension, 0, List.of()).send(player);
        }
        watching = null;
        scripted = false;
        preview = null;
        remaining = 0;
    }

    void clear(ServerPlayer player) {
        hide(player);
        first = second = null;
        wand = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void pick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var editor = current(player);
        if (editor == null || !editor.wand || !player.getMainHandItem().is(Items.STICK)
                || !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || !player.isWithinBlockInteractionRange(event.getPos(), 1.0)) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        // 主手木棍在客户端可能返回继续尝试副手，拦截第二次方块操作但不重复选点。
        if (event.getHand() == InteractionHand.MAIN_HAND) editor.point(player, event.getPos(), !player.isShiftKeyDown());
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || SESSIONS.isEmpty()) return;
        var editor = SESSIONS.get(player.getUUID());
        if (editor == null) return;
        if (!player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            editor.first = editor.second = null;
            editor.wand = false;
            if (!editor.scripted) {
                editor.hide(player);
                SESSIONS.remove(player.getUUID());
                return;
            }
        }
        if (editor.preview == null) return;
        if (--editor.remaining <= 0) {
            editor.hide(player);
        } else if (editor.watching != null && editor.remaining % 5 == 0) {
            var zone = ZoneRuntime.rules(player.level()).zones.get(editor.watching);
            if (zone == null) {
                editor.hide(player);
            } else {
                var next = ZonePreview.of(zone);
                if (!next.equals(editor.preview)) {
                    editor.preview = next;
                    next.send(player);
                }
            }
        }
    }

    @SubscribeEvent
    public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var editor = SESSIONS.remove(player.getUUID());
        if (editor != null) editor.hide(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SESSIONS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) { SESSIONS.clear(); }
}
