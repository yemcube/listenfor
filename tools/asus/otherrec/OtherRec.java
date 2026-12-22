import android.media.AudioRecord;
import android.os.Looper;

/** A second microphone user, run from the shell: args are audio source and seconds. */
public class OtherRec {
    public static void main(String[] args) {
        Looper.prepareMainLooper();
        int source = Integer.parseInt(args[0]);
        long end = System.currentTimeMillis() + 1000L * Integer.parseInt(args[1]);
        int min = AudioRecord.getMinBufferSize(16000, 16, 2);
        AudioRecord record = new AudioRecord(source, 16000, 16, 2, min * 4);
        record.startRecording();
        short[] buffer = new short[1600];
        while (System.currentTimeMillis() < end) {
            if (record.read(buffer, 0, buffer.length) < 0) break;
        }
        record.stop();
        record.release();
        System.out.println("other recorder done");
    }
}
