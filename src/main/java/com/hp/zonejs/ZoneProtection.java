package com.hp.zonejs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

@EventBusSubscriber(modid = "zonejs")
public final class ZoneProtection {
    private static boolean blocked(ZoneStore store, String key, BlockPos pos, ServerPlayer player) {
        return store.denied(key, pos.getX(), pos.getY(), pos.getZ(), player, null);
    }

    private static boolean canceled(ZoneStore store, ServerPlayer player, ZoneSignal signal, String reason, ZoneEvent.Action action) {
        var pos = action.pos();
        for (var zone : store.index.orderedAt(pos.getX(), pos.getY(), pos.getZ())) {
            if (zone.isActive() && !zone.exempt(player) && signal.canceled(new ZoneEvent(player, zone, reason, action))) return true;
        }
        return false;
    }

    private static boolean item(ServerPlayer player, ItemStack stack) {
        var store = ZoneRuntime.rules(player.serverLevel());
        if (stack.isEmpty() || !store.uses("itemUse")) return false;
        return store.denied("itemUse", player.getBlockX(), player.getBlockY(), player.getBlockZ(), player,
                "item:" + BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    @SubscribeEvent
    public static void breaking(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        var store = ZoneRuntime.rules(player.serverLevel());
        if (blocked(store, "blockBreak", event.getPos(), player)
                || ZoneSignal.BLOCK_BREAK.listening() && canceled(store, player, ZoneSignal.BLOCK_BREAK, "blockBreak",
                new ZoneEvent.Action(event.getPos(), event.getState(), InteractionHand.MAIN_HAND, player.getMainHandItem(), null))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var store = ZoneRuntime.rules(level);
        var actor = event.getEntity() instanceof ServerPlayer player ? player : null;
        boolean listen = actor != null && ZoneSignal.BLOCK_PLACE.listening();
        if (!listen && !store.uses("blockPlace")) return;
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                if (blocked(store, "blockPlace", snapshot.getPos(), actor)) {
                    event.setCanceled(true);
                    return;
                }
            }
        } else if (blocked(store, "blockPlace", event.getPos(), actor)) {
            event.setCanceled(true);
            return;
        }
        if (!listen) return;
        // 所有方块先通过静态规则。多方块放置任意一处取消即撤销整次操作。
        var snapshots = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : java.util.List.of(event.getBlockSnapshot());
        for (var snapshot : snapshots) {
            if (canceled(store, actor, ZoneSignal.BLOCK_PLACE, "blockPlace",
                    new ZoneEvent.Action(snapshot.getPos(), snapshot.getCurrentState(), null, null, null))) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void blockClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // 方块本身也可以消费手持物品，旁观者打开容器时不会检查单独的使用标志。
        var store = ZoneRuntime.rules(player.serverLevel());
        if (blocked(store, "blockInteract", event.getPos(), player) || item(player, event.getItemStack())
                || ZoneSignal.BLOCK_INTERACT.listening() && canceled(store, player, ZoneSignal.BLOCK_INTERACT, "blockInteract",
                new ZoneEvent.Action(event.getPos(), player.serverLevel().getBlockState(event.getPos()), event.getHand(), event.getItemStack(), null))) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void itemClick(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && item(player, event.getItemStack())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void startUse(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer player && item(player, event.getItem())) event.setCanceled(true);
    }

    private static boolean interaction(PlayerInteractEvent event, Entity target) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return false;
        var store = ZoneRuntime.rules(player.serverLevel());
        return blocked(store, "entityInteract", target.blockPosition(), player) || item(player, event.getItemStack())
                || ZoneSignal.ENTITY_INTERACT.listening() && canceled(store, player, ZoneSignal.ENTITY_INTERACT,
                event instanceof PlayerInteractEvent.EntityInteractSpecific ? "entityInteractSpecific" : "entityInteract",
                new ZoneEvent.Action(target.blockPosition(), null, event.getHand(), event.getItemStack(), target));
    }

    @SubscribeEvent
    public static void entityClick(PlayerInteractEvent.EntityInteract event) {
        if (interaction(event, event.getTarget())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void preciseClick(PlayerInteractEvent.EntityInteractSpecific event) {
        if (interaction(event, event.getTarget())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void pickup(ItemEntityPickupEvent.Pre event) {
        if (event.getPlayer() instanceof ServerPlayer player
                && blocked(ZoneRuntime.rules(player.serverLevel()), "itemPickup", player.blockPosition(), player)) {
            event.setCanPickup(TriState.FALSE);
        }
    }

    private static boolean pvp(ServerPlayer attacker, Entity target) {
        if (!(target instanceof ServerPlayer victim) || victim == attacker) return false;
        return blocked(ZoneRuntime.rules(victim.serverLevel()), "pvp", victim.blockPosition(), attacker)
                || blocked(ZoneRuntime.rules(attacker.serverLevel()), "pvp", attacker.blockPosition(), attacker);
    }

    @SubscribeEvent
    public static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && pvp(player, event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void damage(LivingIncomingDamageEvent event) {
        var target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level)) return;
        var attacker = event.getSource().getEntity() instanceof ServerPlayer player ? player : null;
        if (blocked(ZoneRuntime.rules(level), "damage", target.blockPosition(), attacker)
                || (attacker != null && pvp(attacker, target))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void explosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var store = ZoneRuntime.rules(level);
        if (!store.uses("explosion")) return;
        event.getAffectedBlocks().removeIf(pos -> blocked(store, "explosion", pos, null));
        event.getAffectedEntities().removeIf(entity -> blocked(store, "explosion", entity.blockPosition(), null));
    }

    @SubscribeEvent
    public static void spawn(MobSpawnEvent.PositionCheck event) {
        if (event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()
                && blocked(ZoneRuntime.rules(level), "mobSpawn", event.getEntity().blockPosition(), null)) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }
}
