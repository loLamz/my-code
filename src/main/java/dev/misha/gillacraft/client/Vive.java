package dev.misha.gillacraft.client;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.slf4j.LoggerFactory;

/** Vivecraft's public API (1.3+) through reflection, so the mod also runs without VR installed. */
final class Vive {
    private Vive() {}

    record Pose(Vec3 head, Vec3 main, Vec3 off, Quaternionf mainRot, Quaternionf offRot, boolean leftHanded) {}

    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("vivecraft");
    private static boolean broken;
    private static Object api;
    private static Method isActive, isSeated, tickPose, renderPose, head, mainHand, offHand, leftHanded, pos, rot, pulse;
    private static Object[] handParts;

    private static boolean ready() {
        if (!PRESENT || broken) return false;
        if (api != null) return true;
        try {
            Class<?> client = Class.forName("org.vivecraft.api.client.VRClientAPI"), pose = Class.forName("org.vivecraft.api.data.VRPose"),
                data = Class.forName("org.vivecraft.api.data.VRBodyPartData"), part = Class.forName("org.vivecraft.api.data.VRBodyPart");
            isActive = client.getMethod("isVRActive");
            isSeated = client.getMethod("isSeated");
            tickPose = client.getMethod("getPreTickWorldPose");
            renderPose = client.getMethod("getWorldRenderPose");
            head = pose.getMethod("getHead");
            mainHand = pose.getMethod("getMainHand");
            offHand = pose.getMethod("getOffHand");
            leftHanded = pose.getMethod("isLeftHanded");
            pos = data.getMethod("getPos");
            rot = data.getMethod("getRotation");
            pulse = client.getMethod("triggerHapticPulse", part, float.class, float.class, float.class, float.class);
            handParts = new Object[] {part.getField("MAIN_HAND").get(null), part.getField("OFF_HAND").get(null)};
            api = client.getMethod("instance").invoke(null);
            return api != null;
        } catch (ReflectiveOperationException | LinkageError e) {
            return fail(e);
        }
    }

    private static boolean fail(Throwable e) {
        broken = true;
        LoggerFactory.getLogger("GillaCraft").error("Vivecraft 1.3 or newer is needed for gorilla arms in VR; falling back to keyboard movement", e);
        return false;
    }

    /** Standing VR only. Seated mode has no real arms, so it plays like keyboard. */
    static boolean active() {
        try {
            return ready() && (boolean) isActive.invoke(api) && !(boolean) isSeated.invoke(api);
        } catch (ReflectiveOperationException e) {
            return fail(e);
        }
    }

    static Pose tickPose() { return read(tickPose); }
    static Pose renderPose() { return read(renderPose); }

    private static Pose read(Method which) {
        if (!active()) return null;
        try {
            Object p = which.invoke(api);
            if (p == null) return null;
            Object h = head.invoke(p), m = mainHand.invoke(p), o = offHand.invoke(p);
            if (h == null || m == null || o == null) return null;
            return new Pose((Vec3) pos.invoke(h), (Vec3) pos.invoke(m), (Vec3) pos.invoke(o),
                new Quaternionf((Quaternionfc) rot.invoke(m)), new Quaternionf((Quaternionfc) rot.invoke(o)), (boolean) leftHanded.invoke(p));
        } catch (ReflectiveOperationException e) {
            fail(e);
            return null;
        }
    }

    static void buzz(boolean main, float seconds, float strength) {
        if (!active()) return;
        try {
            pulse.invoke(api, handParts[main ? 0 : 1], seconds, 160F, strength, 0F);
        } catch (ReflectiveOperationException e) {
            fail(e);
        }
    }

    static void buzzBoth(float seconds, float strength) {
        buzz(true, seconds, strength);
        buzz(false, seconds, strength);
    }
}
