import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Plays one recording through the loudspeaker of a device, for air_check.ps1 (#1221); run by app_process, not part
 * of the app. Arguments: a 16 kHz 16-bit mono WAV file, and optionally a gain, and where (s) to put how long (ms) of
 * silence into it. The media volume of the device decides how loud it is.
 */
public class AirPlayer {
    private static final int RATE = 16000;

    public static void main(String[] args) throws IOException, InterruptedException {
        File file = new File(args[0]);
        byte[] bytes = new byte[(int) file.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            in.readFully(bytes);
        }
        ByteBuffer wav = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int at = 12;
        while (!new String(bytes, at, 4, "US-ASCII").equals("data")) at += 8 + wav.getInt(at + 4);
        int count = Math.min(wav.getInt(at + 4), bytes.length - at - 8) / 2;
        float gain = args.length > 1 ? Float.parseFloat(args[1]) : 1f;
        int cut = args.length > 3 ? Math.min(count, (int) (Float.parseFloat(args[2]) * RATE)) : count;
        int gap = args.length > 3 ? Integer.parseInt(args[3]) * RATE / 1000 : 0;
        // Half a second of silence at both ends: the loudspeaker may swallow the first moment.
        int edge = RATE / 2;
        short[] sound = new short[edge + count + gap + edge];
        for (int i = 0; i < count; i++) {
            float sample = wav.getShort(at + 8 + i * 2) * gain;
            sound[edge + i + (i < cut ? 0 : gap)] = (short) Math.max(-32768, Math.min(32767, sample));
        }
        AudioTrack track = new AudioTrack(
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            sound.length * 2, AudioTrack.MODE_STATIC, 0);
        track.write(sound, 0, sound.length);
        // WAIT=1: ready to play at once, when the script says so on the input: the microphone does not wait long.
        if ("1".equals(System.getenv("WAIT"))) {
            System.out.println("READY");
            System.in.read();
        }
        System.out.println("PLAY " + System.currentTimeMillis());
        track.play();
        long until = System.currentTimeMillis() + sound.length * 1000L / RATE + 500;
        while (track.getPlaybackHeadPosition() < sound.length && System.currentTimeMillis() < until) Thread.sleep(20);
        System.out.println(track.getPlaybackHeadPosition() >= sound.length ? "DONE" : "CUT " + track.getPlaybackHeadPosition());
        track.release();
        System.exit(0);
    }
}
