import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Records from the microphone of the listening device as the keyboard does (16 kHz, speech recognition), for
 * air_check.ps1 (#1221), to tell how loud the speech is there and how loud the room is. Run by app_process as the app
 * while its screen is open, never while the keyboard listens. Argument: seconds. Writes a WAV file to standard output.
 */
public class AirMeter {
    public static void main(String[] args) throws IOException {
        int samples = (int) (Float.parseFloat(args[0]) * 16000);
        int least = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(least, 64000));
        record.startRecording();
        ByteArrayOutputStream sound = new ByteArrayOutputStream();
        byte[] block = new byte[3200];
        while (sound.size() < samples * 2) {
            int read = record.read(block, 0, Math.min(block.length, samples * 2 - sound.size()));
            if (read <= 0) break;
            sound.write(block, 0, read);
        }
        record.stop();
        record.release();
        ByteBuffer head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        head.put("RIFF".getBytes()).putInt(36 + sound.size()).put("WAVEfmt ".getBytes()).putInt(16)
            .putShort((short) 1).putShort((short) 1).putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16)
            .put("data".getBytes()).putInt(sound.size());
        System.out.write(head.array());
        sound.writeTo(System.out);
        System.out.flush();
        System.exit(0);
    }
}
