package dev.misha.gillacraft;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.misha.gillacraft.client.ColorScreen;
import java.lang.reflect.Field;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

/** Follows orders from PlaytestServer: screenshots, key presses, and moving the fake VR hands. */
public final class PlaytestClient implements ClientModInitializer {
    private int age, screenAge, orderAge;
    private String order = "", pendingShot;
    private int shotStage;
    private Vector3f[] devices;
    private net.minecraft.client.gui.screens.Screen lastScreen;

    private static boolean isVr() {
        return Minecraft.getInstance().getUser().getName().equals("TesterB");
    }

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.ALLOW_GAME.register((text, overlay) -> {
            String s = text.getString();
            if (!s.startsWith("PT:")) return true;
            take(s.substring(3));
            return false;
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void take(String s) {
        Minecraft mc = Minecraft.getInstance();
        if (s.equals("quit")) { mc.stop(); return; }
        if (s.startsWith("shot ")) { pendingShot = s.substring(5); shotStage = 0; return; }
        LocalPlayer me = mc.player;
        if (s.equals("grab")) {
            if (ApeState.of(me).monster) for (Player p : mc.level.players()) if (p != me) ClientPlayNetworking.send(new Net.Grab(p.getId()));
            return;
        }
        if (s.startsWith("rip ")) {
            if (ApeState.of(me).monster) ClientPlayNetworking.send(new Net.Rip(s.endsWith("arm") ? Net.Rip.ARM : s.endsWith("head") ? Net.Rip.HEAD : Net.Rip.TEAR));
            return;
        }
        order = s;
        orderAge = 0;
    }

    private void save(String name) {
        Minecraft mc = Minecraft.getInstance();
        RenderTarget target = mc.getMainRenderTarget();
        if (isVr() && !name.startsWith("00")) try { // what the left eye sees
            Class<?> c = Class.forName("org.vivecraft.client_vr.ClientDataHolderVR");
            Object renderer = c.getField("vrRenderer").get(c.getMethod("getInstance").invoke(null));
            RenderTarget eye = (RenderTarget) renderer.getClass().getField("framebufferEye0").get(renderer);
            if (eye != null) target = eye;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        Screenshot.grab(mc.gameDirectory, (isVr() ? "vr_" : "flat_") + name + ".png", target, t -> {});
    }

    private void tick(Minecraft mc) {
        age++;
        // Nothing ever focuses a window on the build machine, so the game would sit on the pause menu.
        mc.options.pauseOnLostFocus = false;
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null);
        if (mc.screen != lastScreen) { lastScreen = mc.screen; screenAge = 0; }
        if (mc.screen != null) screenAge++; else screenAge = 0;
        if (mc.screen instanceof ColorScreen screen) {
            if (screenAge == 40) save("00_colour_screen");
            if (screenAge == 55) { // click a preset swatch the way a player would
                int left = screen.width / 2 - 12, top = Math.max(30, screen.height / 2 - 90) + 104 + 6, i = isVr() ? 5 : 1;
                screen.mouseClicked(left + i % 6 * 21 + 8, top + i / 6 * 17 + 7, 0);
            }
            if (screenAge == 80) save("00_colour_picked");
            if (screenAge == 95) screen.onClose();
            return;
        }
        LocalPlayer me = mc.player;
        if (me == null) return;
        if (mc.screen instanceof DeathScreen && screenAge > 70) { me.respawn(); mc.setScreen(null); return; }
        if (pendingShot != null) {
            // one from the eyes, one from outside
            if (shotStage == 2) save(pendingShot + "_eyes");
            if (shotStage == 4 && !isVr()) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            if (shotStage == 12) { save(pendingShot + "_outside"); mc.options.setCameraType(CameraType.FIRST_PERSON); pendingShot = null; }
            shotStage++;
        }
        orderAge++;
        if (isVr()) vr(mc, me); else flat(mc, me);
    }

    private void flat(Minecraft mc, LocalPlayer me) {
        boolean climb = order.equals("climb"), launch = order.equals("launch");
        mc.options.keyUp.setDown(climb);
        if (climb) { me.setYRot(0); me.setXRot(0); }
        if (launch) { me.setYRot(0); me.setXRot(-20); }
        mc.options.keyShift.setDown(launch && orderAge > 15 && orderAge < 40);
        mc.options.keyJump.setDown(launch && orderAge > 20 && orderAge < 24);
    }

    /** Vivecraft's NullVR keeps its fake devices in a private array: 0 main hand, 1 off hand, and one for the head. */
    private void vr(Minecraft mc, LocalPlayer me) {
        try {
            if (devices == null) {
                Class<?> c = Class.forName("org.vivecraft.client_vr.provider.nullvr.NullVR");
                Object vr = c.getMethod("get").invoke(null);
                if (vr == null) return;
                Field f = c.getDeclaredField("deviceOffsets");
                f.setAccessible(true);
                devices = (Vector3f[]) f.get(vr);
            }
            float floor = 1.62F - 0.78F; // where the ground is, seen from the headset
            Vector3f right = new Vector3f(0.3F, 1.05F, -0.35F), left = new Vector3f(-0.3F, 1.05F, -0.35F);
            if (order.equals("vrclimb")) {
                right.set(0.2F, 2.05F, -0.1F);
                left.set(-0.2F, 2.05F, -0.1F);
            }
            if (order.equals("vrwalk") && orderAge > 25) {
                // Both hands: reach forward in the air, push down, sweep back.
                float t = orderAge % 16 / 16F;
                float z = t < 0.4F ? -0.6F + 0F : -0.6F + (t - 0.4F) / 0.6F * 0.9F, y = t < 0.4F ? floor + 0.35F - t * 0.9F : floor - 0.12F;
                right.set(0.25F, y, z);
                left.set(-0.25F, y, z);
            } else if (order.equals("vrclimb") && orderAge > 25) {
                // Reach over the block in front, then push down on its top.
                float t = Math.min(1, (orderAge - 25) / 30F), y = 2.05F - t * 0.8F;
                right.set(0.2F, y, -0.55F);
                left.set(-0.2F, y, -0.55F);
            } else if (order.equals("struggle")) {
                float w = orderAge % 4 < 2 ? 0.2F : 0.7F;
                right.x = w;
                left.x = -w;
            }
            devices[index("RIGHT_CONTROLLER")].set(right);
            devices[index("LEFT_CONTROLLER")].set(left);
            if (orderAge % 10 == 0 && (order.equals("vrclimb") || me.level().dimension() == GillaCraft.BACKROOMS))
                System.out.printf("CI VR %s %d pos=%.2f %.2f %.2f feet=%.2f lift=%.2f pose=%s fps=%d%n", me.level().dimension().location().getPath(), orderAge, me.getX(), me.getY(), me.getZ(), me.getBoundingBox().minY, ApeState.of(me).lift, me.getPose(), mc.getFps());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int index(String name) throws ReflectiveOperationException {
        for (Class<?> c = Class.forName("org.vivecraft.client_vr.provider.MCVR"); c != null; c = c.getSuperclass())
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.getInt(null);
            } catch (NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(name);
    }
}
