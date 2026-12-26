package dev.misha.gillacraft.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.misha.gillacraft.ApeState;
import dev.misha.gillacraft.GillaCraft;
import dev.misha.gillacraft.Net;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class GillaClient implements ClientModInitializer {
    private static final RenderType PING = RenderType.textSeeThrough(GillaCraft.id("textures/entity/ping.png"));
    private static final int PING_LIFE = 30;

    private record Ping(Vec3 at, float loud, int born) {}

    private static final List<Ping> pings = new ArrayList<>();
    private static Net.Hud hud = new Net.Hud(false, -1, -1);
    private static int openPicker = -1, clock, nextBeat;
    private static boolean attackWas, useWas, jumpWas, ripped;
    private static Vec3 handGap;

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(GillaCraft.BODY_PART, BodyPartRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(Net.OpenPicker.TYPE, (p, ctx) -> openPicker = p.color());
        ClientPlayNetworking.registerGlobalReceiver(Net.State.TYPE, (p, ctx) -> state(p));
        ClientPlayNetworking.registerGlobalReceiver(Net.Hands.TYPE, (p, ctx) -> {
            if (ctx.player().level().getEntity(p.entity()) instanceof Player other && other != ctx.player()) p.applyTo(ApeState.of(other));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.Gore.TYPE, (p, ctx) -> Blood.burst(p.pos(), p.dir(), p.amount()));
        ClientPlayNetworking.registerGlobalReceiver(Net.Noise.TYPE, (p, ctx) -> pings.add(new Ping(p.pos(), p.loudness(), clock)));
        ClientPlayNetworking.registerGlobalReceiver(Net.Talk.TYPE, (p, ctx) -> {
            if (ctx.player().level().getEntity(p.entity()) instanceof Player other) ApePose.of(other).talk = Math.max(ApePose.of(other).talk, p.level());
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.Hud.TYPE, (p, ctx) -> hud = p);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(GillaClient::forget));
        ClientTickEvents.END_CLIENT_TICK.register(GillaClient::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            ApeRenderer.firstPersonArms(ctx);
            Blood.render(ctx);
            pings(ctx);
        });
        HudRenderCallback.EVENT.register(GillaClient::hud);
    }

    private static void forget() {
        ApeState.CLIENT.clear();
        ApePose.ALL.clear();
        pings.clear();
        Blood.clear();
        ApeMotion.reset();
        hud = new Net.Hud(false, -1, -1);
        openPicker = -1;
    }

    private static void state(Net.State packet) {
        Minecraft mc = Minecraft.getInstance();
        ApeState s = ApeState.CLIENT.computeIfAbsent(packet.player(), id -> new ApeState());
        boolean wasMonster = s.monster;
        int before = s.missing;
        packet.applyTo(s);
        Player p = mc.level == null ? null : mc.level.getPlayerByUUID(packet.player());
        if (p == null) return;
        if (wasMonster != s.monster) {
            p.refreshDimensions();
            ApePose.ALL.remove(packet.player());
        }
        if (p == mc.player && s.missing != 0 && s.missing != before) Vive.buzzBoth(1.2F, 1);
    }

    private static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.isPaused()) return;
        clock++;
        if (openPicker >= 0 && mc.screen == null) {
            mc.setScreen(new ColorScreen(openPicker));
            openPicker = -1;
        }
        ApePose.tickAll(mc.level);
        Blood.tick(mc.level);
        pings.removeIf(x -> clock - x.born > PING_LIFE);
        ApeState me = ApeState.of(p);
        if (me.monster) hunt(mc, p, me);
        else {
            if (me.heldBy >= 0) held(mc, p, me);
            if (hud.monsterDistance() >= 0 && hud.monsterDistance() <= 32 && p.isAlive() && --nextBeat <= 0) {
                float near = 1 - hud.monsterDistance() / 32F;
                nextBeat = (int) Mth.lerp(near, 34, 11);
                p.playNotifySound(GillaCraft.HEARTBEAT, SoundSource.AMBIENT, 0.25F + near * 0.75F, 1);
                Vive.buzzBoth(0.06F, 0.2F + near * 0.6F);
            }
        }
        attackWas = mc.options.keyAttack.isDown();
        useWas = mc.options.keyUse.isDown();
        jumpWas = p.input != null && p.input.jumping;
    }

    private static void held(Minecraft mc, LocalPlayer p, ApeState me) {
        if (clock % 4 == 0) Vive.buzzBoth(0.1F, 0.9F);
        boolean fight = p.input.jumping && !jumpWas;
        if (me.vr) { // thrash your real arms
            Vec3 gap = new Vec3(me.left).subtract(new Vec3(me.right));
            fight = handGap != null && gap.distanceTo(handGap) > 0.16 && clock % 2 == 0;
            handGap = gap;
        }
        if (fight) ClientPlayNetworking.send(new Net.Struggle());
    }

    // ------------------------------------------------------------------ being the monster

    private static Player prey(LocalPlayer p) {
        for (Player o : p.level().players()) if (ApeState.peek(o).heldBy == p.getId()) return o;
        return null;
    }

    private static void hunt(Minecraft mc, LocalPlayer p, ApeState me) {
        Player prey = prey(p);
        boolean attack = mc.options.keyAttack.isDown() && mc.screen == null, use = mc.options.keyUse.isDown() && mc.screen == null;
        if (prey == null) {
            ripped = false;
            handGap = null;
            if (me.vr && (attack && !attackWas || use && !useWas)) { // whoever a claw is touching
                for (Player o : p.level().players()) {
                    if (o == p || !o.isAlive()) continue;
                    var box = o.getBoundingBox().inflate(0.35);
                    if (box.contains(p.position().add(new Vec3(me.left))) || box.contains(p.position().add(new Vec3(me.right)))) {
                        ClientPlayNetworking.send(new Net.Grab(o.getId()));
                        break;
                    }
                }
            }
            return;
        }
        if (me.vr) {
            // Pull your hands apart: up and down takes the head, sideways an arm, sideways and hard the whole body.
            Vec3 gap = new Vec3(me.left).subtract(new Vec3(me.right));
            double speed = handGap == null ? 0 : (gap.length() - handGap.length()) * 20;
            handGap = gap;
            if (!ripped && gap.length() > 0.95 && speed > 0.4) {
                ripped = true;
                rip(Math.abs(gap.y) > gap.horizontalDistance() ? Net.Rip.HEAD : speed > 4.5 ? Net.Rip.TEAR : Net.Rip.ARM);
                Vive.buzzBoth(0.35F, 1);
            } else if (ripped && gap.length() < 0.6) ripped = false;
        } else if (attack && !attackWas) rip(Net.Rip.ARM);
        else if (use && !useWas) rip(Net.Rip.TEAR);
        else if (p.input.jumping && !jumpWas) rip(Net.Rip.HEAD);
        else if (p.input.shiftKeyDown) rip(Net.Rip.DROP);
    }

    private static void rip(int kind) {
        ClientPlayNetworking.send(new Net.Rip(kind));
    }

    /** Sounds the monster heard, as rings that show through walls. */
    private static void pings(WorldRenderContext ctx) {
        if (pings.isEmpty() || ctx.consumers() == null) return;
        VertexConsumer out = ctx.consumers().getBuffer(PING);
        Vec3 cam = ctx.camera().getPosition();
        float partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        var m = ctx.matrixStack().last().pose();
        var l = ctx.camera().getLeftVector();
        var u = ctx.camera().getUpVector();
        for (Ping p : pings) {
            Vec3 c = p.at.subtract(cam);
            float t = (clock - p.born + partial) / PING_LIFE, r = 0.4F + t * 3.4F * (0.4F + p.loud), fade = (1 - t) * (0.35F + 0.65F * p.loud);
            int color = (int) (255 * fade) << 24 | 0xFF3C28;
            for (int i = 0; i < 4; i++) {
                float s = i == 0 || i == 3 ? r : -r, v = i < 2 ? -r : r;
                out.addVertex(m, (float) c.x + l.x() * s + u.x() * v, (float) c.y + l.y() * s + u.y() * v, (float) c.z + l.z() * s + u.z() * v).setColor(color)
                    .setUv(s < 0 ? 0 : 1, v < 0 ? 0 : 1).setLight(LightTexture.FULL_BRIGHT);
            }
        }
    }

    // ------------------------------------------------------------------ text on screen

    private static void hud(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.options.hideGui || !hud.running() && hud.roomTicks() < 0) return;
        ApeState me = ApeState.peek(p);
        int x = g.guiWidth() / 2, y = 14;
        if (me.monster) {
            boolean holding = prey(p) != null;
            line(g, Component.translatable(holding ? me.vr ? "gillacraft.hud.rip.vr" : "gillacraft.hud.rip" : "gillacraft.hud.monster").withStyle(ChatFormatting.RED), x, y);
            return;
        }
        if (me.heldBy >= 0) line(g, Component.translatable(me.vr ? "gillacraft.hud.held.vr" : "gillacraft.hud.held").withStyle(ChatFormatting.DARK_RED), x, g.guiHeight() / 2 + 24);
        if (hud.roomTicks() > 0) {
            int s = hud.roomTicks() / 20;
            line(g, Component.translatable("gillacraft.hud.rooms", String.format("%d:%02d", s / 60, s % 60)).withStyle(ChatFormatting.YELLOW), x, y);
            y += 12;
        } else if (hud.roomTicks() == 0) {
            line(g, Component.translatable("gillacraft.hud.rooms.now").withStyle(ChatFormatting.RED), x, y);
            y += 12;
        }
        if (hud.monsterDistance() >= 0 && hud.monsterDistance() <= 50) line(g, Component.translatable("gillacraft.hud.near").withStyle(ChatFormatting.RED), x, y);
    }

    private static void line(GuiGraphics g, Component text, int x, int y) {
        var font = Minecraft.getInstance().font;
        int w = font.width(text);
        g.fill(x - w / 2 - 4, y - 3, x + w / 2 + 4, y + 10, 0x90000000);
        g.drawString(font, text, x - w / 2, y, 0xFFFFFF);
    }
}
