package com.hp.zonejs;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "zonejs", value = Dist.CLIENT)
public final class ZoneOverlay {
    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        ZonePreview.visible = null;
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        var preview = ZonePreview.visible;
        if (preview == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var client = Minecraft.getInstance();
        if (client.level == null || !preview.dimension().equals(client.level.dimension().location().toString())) return;
        var camera = event.getCamera().getPosition();
        var lines = client.renderBuffers().bufferSource().getBuffer(RenderType.lines());
        int color = preview.color();
        // 与原版结构方块共用线框批次。最大方块也在区内，外沿向外多取一格。
        for (var b : preview.boxes()) {
            var box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0).inflate(0.003);
            if (!event.getFrustum().isVisible(box)) continue;
            LevelRenderer.renderLineBox(event.getPoseStack(), lines, box.move(-camera.x, -camera.y, -camera.z),
                    (color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, 1F);
        }
        var pose = event.getPoseStack().last();
        for (var g : preview.guides()) {
            var b = g.bounds();
            var box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX()+1.0, b.maxY()+1.0, b.maxZ()+1.0);
            if (!event.getFrustum().isVisible(box)) continue;
            int rgb = g.cut() ? 0xd67bff : color;
            double low = b.minY()-camera.y, high = b.maxY()+1.0-camera.y;
            if (g.type().equals("box")) {
                LevelRenderer.renderLineBox(event.getPoseStack(), lines, box.inflate(0.003).move(-camera.x,-camera.y,-camera.z),
                        (rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F, 1F);
            } else if (g.type().equals("polygon")) {
                var p = g.points();
                for (int i = 0; i < p.size(); i += 2) {
                    int j = (i+2) % p.size();
                    double x = p.get(i)+0.5-camera.x, z = p.get(i+1)+0.5-camera.z;
                    double a = p.get(j)+0.5-camera.x, c = p.get(j+1)+0.5-camera.z;
                    line(pose,lines,rgb,x,low,z,a,low,c);
                    line(pose,lines,rgb,x,high,z,a,high,c);
                    line(pose,lines,rgb,x,low,z,x,high,z);
                }
            } else {
                double r = (b.maxX()+1.0-b.minX())/2;
                double x = b.minX()+r-camera.x, z = b.minZ()+r-camera.z, y = (low+high)/2;
                for (int i = 0; i < 48; i++) {
                    double t = i*Math.PI/24, u = (i+1)*Math.PI/24;
                    double a = r*Math.cos(t), c = r*Math.sin(t), d = r*Math.cos(u), e = r*Math.sin(u);
                    if (g.type().equals("sphere")) {
                        line(pose,lines,rgb,x+a,y,z+c,x+d,y,z+e);
                        line(pose,lines,rgb,x+a,y+c,z,x+d,y+e,z);
                        line(pose,lines,rgb,x,y+a,z+c,x,y+d,z+e);
                    } else {
                        line(pose,lines,rgb,x+a,low,z+c,x+d,low,z+e);
                        line(pose,lines,rgb,x+a,high,z+c,x+d,high,z+e);
                        if (i%6 == 0) line(pose,lines,rgb,x+a,low,z+c,x+a,high,z+c);
                    }
                }
            }
        }
    }

    private static void line(PoseStack.Pose pose, VertexConsumer lines, int rgb,
                             double x, double y, double z, double a, double b, double c) {
        double dx = a-x, dy = b-y, dz = c-z;
        double length = Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (length == 0) return;
        float nx = (float) (dx/length), ny = (float) (dy/length), nz = (float) (dz/length);
        lines.vertex(pose.pose(),(float)x,(float)y,(float)z).color(0xff000000 | rgb).normal(pose.normal(),nx,ny,nz).endVertex();
        lines.vertex(pose.pose(),(float)a,(float)b,(float)c).color(0xff000000 | rgb).normal(pose.normal(),nx,ny,nz).endVertex();
    }
}
