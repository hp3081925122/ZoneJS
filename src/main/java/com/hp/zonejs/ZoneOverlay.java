package com.hp.zonejs;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.AABB;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "zonejs", value = Dist.CLIENT)
public final class ZoneOverlay {
    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        ZonePreview.visible = null;
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent.AfterOpaqueFeatures event) {
        var preview = ZonePreview.visible;
        if (preview == null) return;
        var client = Minecraft.getInstance();
        if (client.level == null || !preview.dimension().equals(client.level.dimension().identifier().toString())) return;
        var state = event.getLevelRenderState().cameraRenderState;
        var camera = state.pos;
        float width = client.gameRenderer.getGameRenderState().windowRenderState.appropriateLineWidth;
        var lines = client.renderBuffers().bufferSource().getBuffer(RenderTypes.lines());
        int color = preview.color();
        // 与原版结构方块共用线框批次。最大方块也在区内，外沿向外多取一格。
        for (var b : preview.boxes()) {
            var box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0).inflate(0.003);
            if (!state.cullFrustum.isVisible(box)) continue;
            box(event.getPoseStack().last(), lines, width, color, box.move(-camera.x, -camera.y, -camera.z));
        }
        var pose = event.getPoseStack().last();
        for (var g : preview.guides()) {
            var b = g.bounds();
            var box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX()+1.0, b.maxY()+1.0, b.maxZ()+1.0);
            if (!state.cullFrustum.isVisible(box)) continue;
            int rgb = g.cut() ? 0xd67bff : color;
            double low = b.minY()-camera.y, high = b.maxY()+1.0-camera.y;
            if (g.type().equals("box")) {
                box(event.getPoseStack().last(), lines, width, rgb, box.inflate(0.003).move(-camera.x,-camera.y,-camera.z));
            } else if (g.type().equals("polygon")) {
                var p = g.points();
                for (int i = 0; i < p.size(); i += 2) {
                    int j = (i+2) % p.size();
                    double x = p.get(i)+0.5-camera.x, z = p.get(i+1)+0.5-camera.z;
                    double a = p.get(j)+0.5-camera.x, c = p.get(j+1)+0.5-camera.z;
                    line(pose,lines,width,rgb,x,low,z,a,low,c);
                    line(pose,lines,width,rgb,x,high,z,a,high,c);
                    line(pose,lines,width,rgb,x,low,z,x,high,z);
                }
            } else {
                double r = (b.maxX()+1.0-b.minX())/2;
                double x = b.minX()+r-camera.x, z = b.minZ()+r-camera.z, y = (low+high)/2;
                for (int i = 0; i < 48; i++) {
                    double t = i*Math.PI/24, u = (i+1)*Math.PI/24;
                    double a = r*Math.cos(t), c = r*Math.sin(t), d = r*Math.cos(u), e = r*Math.sin(u);
                    if (g.type().equals("sphere")) {
                        line(pose,lines,width,rgb,x+a,y,z+c,x+d,y,z+e);
                        line(pose,lines,width,rgb,x+a,y+c,z,x+d,y+e,z);
                        line(pose,lines,width,rgb,x,y+a,z+c,x,y+d,z+e);
                    } else {
                        line(pose,lines,width,rgb,x+a,low,z+c,x+d,low,z+e);
                        line(pose,lines,width,rgb,x+a,high,z+c,x+d,high,z+e);
                        if (i%6 == 0) line(pose,lines,width,rgb,x+a,low,z+c,x+a,high,z+c);
                    }
                }
            }
        }
    }

    private static void box(PoseStack.Pose pose, VertexConsumer lines, float width, int rgb, AABB box) {
        for (int i = 0; i < 4; i++) {
            double x = (i & 1) == 0 ? box.minX : box.maxX;
            double y = (i & 2) == 0 ? box.minY : box.maxY;
            double z = (i & 1) == 0 ? box.minZ : box.maxZ;
            line(pose,lines,width,rgb,box.minX,y,z,box.maxX,y,z);
            line(pose,lines,width,rgb,x,y,box.minZ,x,y,box.maxZ);
            double zSide = (i & 2) == 0 ? box.minZ : box.maxZ;
            line(pose,lines,width,rgb,x,box.minY,zSide,x,box.maxY,zSide);
        }
    }

    private static void line(PoseStack.Pose pose, VertexConsumer lines, float width, int rgb,
                             double x, double y, double z, double a, double b, double c) {
        double dx = a-x, dy = b-y, dz = c-z;
        double length = Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (length == 0) return;
        float nx = (float) (dx/length), ny = (float) (dy/length), nz = (float) (dz/length);
        lines.addVertex(pose,(float)x,(float)y,(float)z).setColor(0xff000000 | rgb).setNormal(pose,nx,ny,nz).setLineWidth(width);
        lines.addVertex(pose,(float)a,(float)b,(float)c).setColor(0xff000000 | rgb).setNormal(pose,nx,ny,nz).setLineWidth(width);
    }
}
