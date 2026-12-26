package dev.misha.gillacraft;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;

/** Loaded by Simple Voice Chat only when it is installed. Turns how loud people talk into noise the monster hears. */
public final class VoiceHook implements VoicechatPlugin {
    private final Map<UUID, OpusDecoder> decoders = new ConcurrentHashMap<>();

    @Override
    public String getPluginId() {
        return GillaCraft.ID;
    }

    @Override
    public void registerEvents(EventRegistration events) {
        events.registerEvent(MicrophonePacketEvent.class, this::onMicrophone);
        events.registerEvent(PlayerDisconnectedEvent.class, e -> {
            OpusDecoder d = decoders.remove(e.getPlayerUuid());
            if (d != null) d.close();
        });
    }

    private void onMicrophone(MicrophonePacketEvent event) {
        var sender = event.getSenderConnection();
        byte[] opus = event.getPacket().getOpusEncodedData();
        if (sender == null || opus.length == 0 || !(sender.getPlayer().getPlayer() instanceof ServerPlayer player)) return;
        short[] pcm = decoders.computeIfAbsent(player.getUUID(), id -> event.getVoicechat().createDecoder()).decode(opus);
        if (pcm == null || pcm.length == 0) return;
        double sum = 0;
        for (short s : pcm) sum += (double) s * s;
        double db = 20 * Math.log10(Math.sqrt(sum / pcm.length) / 32768 + 1e-9);
        // -50 dB is room noise, -14 dB is shouting into the mic.
        float loud = (float) Math.clamp((db + 50) / 36, 0, 1) * (event.getPacket().isWhispering() ? 0.4F : 1);
        if (loud > 0.08F) player.server.execute(() -> Round.noise(player, loud, true));
    }
}
