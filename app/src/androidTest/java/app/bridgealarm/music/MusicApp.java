package app.bridgealarm.music;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.TextView;

/**
 * Stands in for Spotify on the test phones. What it does with a link depends on how the link's ID
 * starts: "plays" starts at once, "resumes" also starts at once and resumes on focus gain until a
 * Pause button arrives, "button" waits for the Play button, and anything else stays silent.
 *
 * <p>It runs in a process of its own, without the app's libraries. Kotlin needs one of them, so this
 * is the only Java in the project.
 */
public final class MusicApp {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static String opened = "";

    private MusicApp() {}

    private static void log(String text) {
        Log.i("MusicApp", text);
    }

    private static void play(Context context) {
        context.startForegroundService(new Intent(context, Player.class));
    }

    public static final class Screen extends Activity {
        @Override
        protected void onCreate(Bundle state) {
            super.onCreate(state);
            TextView text = new TextView(this);
            text.setText("Music");
            text.setTextSize(40);
            setContentView(text);
            if (state == null) open(getIntent());
        }

        @Override
        protected void onNewIntent(Intent intent) {
            super.onNewIntent(intent);
            open(intent);
        }

        private void open(Intent intent) {
            Uri link = intent.getData();
            // spotify:playlist:ID:play
            opened = link == null ? "" : link.toString().split(":")[2];
            log("Opened " + opened);
            Context app = getApplicationContext();
            if (opened.startsWith("plays") || opened.startsWith("resumes"))
                main.postDelayed(() -> play(app), 800);
        }
    }

    public static final class Buttons extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key == null || key.getAction() != KeyEvent.ACTION_DOWN) return;
            log("Button " + KeyEvent.keyCodeToString(key.getKeyCode()));
            if (key.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PAUSE)
                context.stopService(new Intent(context, Player.class));
            else if (opened.startsWith("plays")
                    || opened.startsWith("button")
                    || opened.startsWith("resumes")) play(context);
        }
    }

    public static final class Player extends Service {
        private static final int RATE = 44_100;
        private AudioManager audio;
        private AudioFocusRequest focus;
        private AudioTrack track;

        @Override
        public void onCreate() {
            super.onCreate();
            NotificationManager notices = getSystemService(NotificationManager.class);
            notices.createNotificationChannel(
                    new NotificationChannel("music", "Music", NotificationManager.IMPORTANCE_LOW));
            startForeground(
                    1,
                    new Notification.Builder(this, "music")
                            .setSmallIcon(android.R.drawable.ic_media_play)
                            .setContentTitle("Music")
                            .build());
            AudioAttributes attributes =
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build();
            short[] tone = new short[RATE];
            for (int i = 0; i < RATE; i++)
                tone[i] = (short) (8_000 * Math.sin(2 * Math.PI * 440 * i / RATE));
            track =
                    new AudioTrack.Builder()
                            .setAudioAttributes(attributes)
                            .setAudioFormat(
                                    new AudioFormat.Builder()
                                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                            .setSampleRate(RATE)
                                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                            .build())
                            .setTransferMode(AudioTrack.MODE_STATIC)
                            .setBufferSizeInBytes(RATE * 2)
                            .build();
            track.write(tone, 0, RATE);
            track.setLoopPoints(0, RATE, -1);
            audio = getSystemService(AudioManager.class);
            focus =
                    new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(attributes)
                            .setOnAudioFocusChangeListener(this::focusChanged)
                            .build();
        }

        /** As music apps do: wait out a short interruption, and stop for a long one. */
        private void focusChanged(int change) {
            log("Focus " + change);
            if (change == AudioManager.AUDIOFOCUS_GAIN) track.play();
            else track.pause();
            if (change == AudioManager.AUDIOFOCUS_LOSS && !opened.startsWith("resumes")) stopSelf();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int id) {
            if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                track.play();
                log("Plays");
            }
            return START_NOT_STICKY;
        }

        @Override
        public void onDestroy() {
            log("Stops");
            track.release();
            audio.abandonAudioFocusRequest(focus);
            super.onDestroy();
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }
    }
}
