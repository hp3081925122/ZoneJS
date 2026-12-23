package com.hp.zonejs;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = "zonejs")
public record ZonePreview(String dimension, int color, List<Bounds> boxes, List<Guide> guides) implements CustomPacketPayload {
    static final int MAX_GUIDES = 32;
    public record Guide(String type, Bounds bounds, boolean cut, List<Integer> points) {}
    static final int MAX_BOXES = 256;
    static final int SELECTION = 0xffbd36;
    static final int ACTIVE = 0x35edc2;
    static final int INACTIVE = 0xff6464;
    static final Type<ZonePreview> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("zonejs", "preview_v2"));
    static final StreamCodec<FriendlyByteBuf, ZonePreview> CODEC = CustomPacketPayload.codec(ZonePreview::write, ZonePreview::read);
    // 仅客户端主线程收包和渲染使用，服务端不会直接操作客户端的预览状态。
    static ZonePreview visible;

    ZonePreview(String dimension, int color, List<Bounds> boxes) { this(dimension, color, boxes, List.of()); }

    public ZonePreview {
        if (boxes.size() > MAX_BOXES) throw new IllegalArgumentException("Too many preview boxes");
        boxes = List.copyOf(boxes);
        if (guides.size() > MAX_GUIDES) throw new IllegalArgumentException("Too many guides");
        guides = List.copyOf(guides);
    }

    static ZonePreview of(Zone zone) {
        var parts = zone.getPieces();
        if (parts.isEmpty() && !zone.getShapeType().equals("box")) {
            var guides = new ArrayList<Guide>();
            if (zone.getShape().guides(guides, false)) {
                return new ZonePreview(zone.getDimension(), zone.isActive() ? ACTIVE : INACTIVE, List.of(), guides);
            }
        }
        return new ZonePreview(zone.getDimension(), zone.isActive() ? ACTIVE : INACTIVE,
                parts.isEmpty() || parts.size() > MAX_BOXES ? List.of(zone.getBounds()) : parts);
    }

    private static ZonePreview read(FriendlyByteBuf buf) {
        String dimension = buf.readUtf();
        int color = buf.readInt();
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_BOXES) throw new IllegalArgumentException("Invalid preview box count");
        var boxes = new ArrayList<Bounds>(count);
        for (int i = 0; i < count; i++) {
            boxes.add(new Bounds(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt()));
        }
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_GUIDES) throw new IllegalArgumentException("Invalid guide count");
        var guides = new ArrayList<Guide>(size);
        for (int i = 0; i < size; i++) {
            String type = buf.readUtf(16);
            var b = new Bounds(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt());
            boolean cut = buf.readVarInt() != 0;
            int n = buf.readVarInt();
            if (n < 0 || n > 512 || n % 2 != 0) throw new IllegalArgumentException("Invalid vertex count");
            var vertices = new ArrayList<Integer>(n);
            for (int j = 0; j < n; j++) vertices.add(buf.readInt());
            guides.add(new Guide(type, b, cut, List.copyOf(vertices)));
        }
        return new ZonePreview(dimension, color, boxes, guides);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeUtf(dimension);
        buf.writeInt(color);
        buf.writeVarInt(boxes.size());
        for (var box : boxes) {
            for (int value : box.encode()) buf.writeInt(value);
        }
        buf.writeVarInt(guides.size());
        for (var guide : guides) {
            buf.writeUtf(guide.type, 16);
            for (int value : guide.bounds.encode()) buf.writeInt(value);
            buf.writeVarInt(guide.cut ? 1 : 0);
            buf.writeVarInt(guide.points.size());
            for (int value : guide.points) buf.writeInt(value);
        }
    }

    @Override public Type<ZonePreview> type() { return TYPE; }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC,
                (packet, context) -> visible = packet.boxes.isEmpty() && packet.guides.isEmpty() ? null : packet);
    }

    void send(ServerPlayer player) { PacketDistributor.sendToPlayer(player, this); }
}
