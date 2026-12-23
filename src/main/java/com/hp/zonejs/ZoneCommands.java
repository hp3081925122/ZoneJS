package com.hp.zonejs;

import net.minecraft.server.permissions.Permissions;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.function.BiFunction;

import static com.mojang.brigadier.arguments.BoolArgumentType.bool;
import static com.mojang.brigadier.arguments.BoolArgumentType.getBool;
import static com.mojang.brigadier.arguments.IntegerArgumentType.getInteger;
import static com.mojang.brigadier.arguments.IntegerArgumentType.integer;
import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.greedyString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

@EventBusSubscriber(modid = "zonejs")
public final class ZoneCommands {
    private static final int PAGE_SIZE = 8;
    private static final List<String> RULES = ZonePolicy.KEYS.stream().sorted().toList();

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(root());
    }

    static LiteralArgumentBuilder<CommandSourceStack> root() {
        var root = literal("zonejs").requires(net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_GAMEMASTERS))
                .executes(c -> help(c.getSource()))
                .then(literal("help").executes(c -> help(c.getSource())));
        for (String action : List.of("list", "here")) {
            boolean here = action.equals("here");
            root.then(literal(action).executes(c -> list(c.getSource(), here, 1))
                    .then(argument("page", integer(1)).executes(c -> list(c.getSource(), here, getInteger(c, "page")))));
        }
        for (String action : List.of("pos1", "pos2", "debug")) {
            root.then(literal(action).executes(c -> position(c.getSource(), action, BlockPos.containing(c.getSource().getPosition())))
                    .then(argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> position(c.getSource(), action, BlockPosArgument.getBlockPos(c, "pos")))));
        }
        for (String action : List.of("wand", "selection", "clear", "hide")) {
            root.then(literal(action).executes(c -> tool(c.getSource(), action)));
        }
        root.then(literal("create").then(argument("id", greedyString())
                .executes(c -> create(c.getSource(), getString(c, "id").strip()))));
        root.then(literal("info").then(uuid().executes(c -> withZone(c, ZoneCommands::info))));
        root.then(literal("show").then(uuid().executes(c -> withZone(c, ZoneCommands::show))));
        root.then(literal("safe").then(uuid().executes(c -> withZone(c, (s, z) -> {
            var pos = z.randomSafePos();
            return pos == null ? fail(s, "no_safe") : send(s, "safe", z.getName(), pos.toShortString());
        }))));
        root.then(literal("active").then(uuid().then(argument("enabled", bool())
                .executes(c -> withZone(c, (s, z) -> updated(s, z.setActive(getBool(c, "enabled"))))))));
        root.then(literal("priority").then(uuid().then(argument("priority", integer())
                .executes(c -> withZone(c, (s, z) -> updated(s, z.setPriority(getInteger(c, "priority"))))))));
        root.then(literal("name").then(uuid().then(argument("name", greedyString())
                .executes(c -> withZone(c, (s, z) -> {
                    String name = getString(c, "name").strip();
                    return name.isBlank() ? fail(s, "blank") : updated(s, z.setName(name));
                })))));
        var tags = uuid();
        for (String action : List.of("add", "remove")) {
            tags.then(literal(action).then(argument("tag", greedyString()).executes(c -> withZone(c, (s, z) -> {
                String tag = getString(c, "tag").strip();
                if (tag.isBlank()) return fail(s, "blank");
                return updated(s, action.equals("add") ? z.addTag(tag) : z.removeTag(tag));
            }))));
        }
        root.then(literal("tag").then(tags));
        var key = argument("key", word()).suggests((c, b) -> SharedSuggestionProvider.suggest(RULES, b));
        for (String value : List.of("allow", "deny", "clear")) {
            key.then(literal(value).executes(c -> withZone(c, (s, z) -> {
                String rule = getString(c, "key");
                if (!ZonePolicy.KEYS.contains(rule)) return fail(s, "unknown_rule", rule);
                return updated(s, value.equals("clear") ? z.clearRule(rule) : z.rule(rule, value.equals("allow")));
            })));
        }
        root.then(literal("rule").then(uuid().then(key)));
        root.then(literal("resize").then(uuid().executes(c -> withZone(c, (s, z) -> resize(s, z, false)))
                .then(literal("confirm").executes(c -> withZone(c, (s, z) -> resize(s, z, true))))));
        root.then(literal("delete").then(uuid().executes(c -> withZone(c, (s, z) -> fail(s, "confirm_delete", z.getName(), copy(z))))
                .then(literal("confirm").executes(c -> withZone(c, (s, z) -> {
                    z.remove();
                    return send(s, "deleted", z.getName(), copy(z));
                })))));
        return root;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> uuid() {
        return argument("uuid", word()).suggests((c, b) -> {
            var ids = ZoneStore.of(c.getSource().getLevel()).zones.keySet().stream()
                    .filter(id -> id.startsWith(b.getRemaining())).limit(64).toList();
            return SharedSuggestionProvider.suggest(ids, b);
        });
    }

    private static int withZone(CommandContext<CommandSourceStack> c, BiFunction<CommandSourceStack, Zone, Integer> action) {
        var source = c.getSource();
        var zone = ZoneStore.of(source.getLevel()).zones.get(getString(c, "uuid"));
        return zone == null ? fail(source, "missing") : action.apply(source, zone);
    }

    private static int send(CommandSourceStack source, String key, Object... args) {
        source.sendSuccess(() -> Component.translatable("zonejs.command." + key, args), false);
        return 1;
    }

    private static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(Component.translatable("zonejs.command." + key, args));
        return 0;
    }

    private static int help(CommandSourceStack source) {
        send(source, "help_read");
        send(source, "help_select");
        return send(source, "help_edit");
    }

    private static Component copy(Zone zone) {
        return Component.literal(zone.getUuid()).withStyle(Style.EMPTY.withUnderlined(true)
                .withClickEvent(new ClickEvent.CopyToClipboard(zone.getUuid())));
    }

    private static Component state(Zone zone) {
        if (!zone.isEnabled()) return Component.translatable("zonejs.command.disabled");
        if (zone.isWaitingForTarget()) return Component.translatable("zonejs.command.waiting");
        return Component.translatable(zone.isActive() ? "zonejs.command.enabled" : "zonejs.command.parent_off");
    }

    private static int row(CommandSourceStack source, Zone zone) {
        return send(source, "row", zone.getName(), zone.getId(), zone.getPriority(), state(zone), copy(zone));
    }

    private static int list(CommandSourceStack source, boolean here, int page) {
        var store = ZoneStore.of(source.getLevel());
        var pos = BlockPos.containing(source.getPosition());
        var all = here ? store.index.at(pos.getX(), pos.getY(), pos.getZ()) : store.zones.values();
        if (all.isEmpty()) return send(source, "empty");
        int pages = (all.size() - 1) / PAGE_SIZE + 1;
        if (page > pages) return fail(source, "page", pages);
        send(source, "list", store.dimension, all.size(), page, pages);
        all.stream().sorted(Zone.ORDER).skip((long) (page - 1) * PAGE_SIZE).limit(PAGE_SIZE).forEach(z -> row(source, z));
        return 1;
    }

    private static int info(CommandSourceStack source, Zone zone) {
        row(source, zone);
        send(source, "shape", zone.getShapeType());
        send(source, "bounds", zone.getMin().toShortString(), zone.getMax().toShortString(), zone.getPieces().size());
        send(source, "details", zone.getSourceType(), zone.getSourceId(), zone.getPlayerCount(), zone.getVisitorCount(),
                zone.isPersistent(), zone.getRemainingTicks());
        send(source, "relations", zone.getParent() == null ? "-" : copy(zone.getParent()), zone.getChildren().size(),
                zone.isFollowing() ? zone.getFollowTargetUuid() : "-");
        send(source, "extra", String.join(", ", zone.getTags()), String.join(", ", zone.getTimerIds()));
        var rules = RULES.stream().filter(k -> zone.getRule(k) != null).map(k -> k + "=" + zone.getRule(k)).toList();
        if (!rules.isEmpty()) send(source, "rules", String.join(", ", rules));
        return 1;
    }

    private static int updated(CommandSourceStack source, Zone zone) {
        return zone.isRemoved() ? fail(source, "removed_by_script") : info(source, zone);
    }

    private static ServerPlayer editor(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null || !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || player.level() != source.getLevel()) {
            fail(source, "player_only");
            return null;
        }
        return player;
    }

    private static int position(CommandSourceStack source, String action, BlockPos pos) {
        if (action.equals("debug")) {
            var store = ZoneStore.of(source.getLevel());
            var hits = store.index.at(pos.getX(), pos.getY(), pos.getZ());
            send(source, "debug", store.dimension, pos.toShortString(), hits.size());
            int count = 0;
            for (String key : RULES) {
                var zone = ZoneStore.decidingZone(hits, key, source.getPlayer(), null);
                if (zone != null) {
                    count++;
                    send(source, "decision", key, zone.getRule(key), zone.getName(), copy(zone));
                }
            }
            if (count == 0) send(source, "default_rules");
            return 1;
        }
        var player = editor(source);
        if (player == null) return 0;
        ZoneEditor.get(player).point(player, pos, action.equals("pos1"));
        return 1;
    }

    private static int tool(CommandSourceStack source, String action) {
        var player = editor(source);
        if (player == null) return 0;
        var editor = ZoneEditor.get(player);
        switch (action) {
            case "wand" -> {
                return send(source, editor.toggleWand() ? "wand_on" : "wand_off");
            }
            case "clear" -> {
                editor.clear(player);
                return send(source, "cleared");
            }
            case "hide" -> {
                editor.hide(player);
                return send(source, "hidden");
            }
            default -> {
                var b = editor.selection();
                if (b == null) return fail(source, "no_selection");
                send(source, "selection", b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ(),
                        (long) b.maxX() - b.minX() + 1, (long) b.maxY() - b.minY() + 1, (long) b.maxZ() - b.minZ() + 1);
                var preview = new ZonePreview(player.level().dimension().identifier().toString(), ZonePreview.SELECTION, List.of(b));
                if (!editor.display(player, null, preview)) send(source, "no_channel");
                return 1;
            }
        }
    }

    private static int show(CommandSourceStack source, Zone zone) {
        var player = editor(source);
        if (player == null) return 0;
        var packet = ZonePreview.of(zone);
        if (!ZoneEditor.get(player).display(player, zone.getUuid(), packet)) return fail(source, "no_channel");
        if (packet.guides().isEmpty() && zone.getPieces().isEmpty() && !zone.getShapeType().equals("box")) {
            send(source, "large_shape", ZonePreview.MAX_GUIDES);
        }
        if (zone.getPieces().size() > ZonePreview.MAX_BOXES) send(source, "outer", ZonePreview.MAX_BOXES);
        return send(source, "shown", zone.getName(), state(zone));
    }

    private static int create(CommandSourceStack source, String id) {
        var player = editor(source);
        if (player == null) return 0;
        var box = ZoneEditor.get(player).selection();
        if (box == null) return fail(source, "no_selection");
        if (id.isBlank()) return fail(source, "blank");
        var level = source.getLevel();
        var zone = ZoneStore.of(level).create(id, box, level.getGameTime());
        return zone.isRemoved() ? fail(source, "removed_by_script") : send(source, "created", id, copy(zone));
    }

    private static int resize(CommandSourceStack source, Zone zone, boolean confirm) {
        var player = editor(source);
        if (player == null) return 0;
        var b = ZoneEditor.get(player).selection();
        if (b == null) return fail(source, "no_selection");
        if (!confirm) return fail(source, "confirm_resize", zone.getName(), copy(zone));
        return updated(source, zone.setBounds(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()));
    }
}
