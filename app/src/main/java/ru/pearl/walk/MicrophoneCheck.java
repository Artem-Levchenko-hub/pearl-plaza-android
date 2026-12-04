package ru.pearl.walk;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shows the same local recognition results used for the in-game microphone. */
final class MicrophoneCheck {
    final AlertDialog dialog;
    final TextView status;
    final TextView transcript;

    MicrophoneCheck(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        int horizontal = Math.round(24 * density);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(horizontal, Math.round(12 * density), horizontal, 0);

        status = new TextView(context);
        status.setTextSize(14);
        content.addView(status);

        TextView label = new TextView(context);
        label.setText("Последняя фраза");
        label.setPadding(0, Math.round(16 * density), 0, Math.round(4 * density));
        content.addView(label);

        transcript = new TextView(context);
        transcript.setTextSize(18);
        transcript.setTextIsSelectable(true);
        transcript.setMinLines(2);
        transcript.setText("—");
        content.addView(transcript);

        dialog = new AlertDialog.Builder(context).setTitle("Проверка микрофона").setView(content)
                .setPositiveButton("Готово", null).create();
        showStatus(NpcVoiceInput.Status.IDLE);
    }

    void showStatus(NpcVoiceInput.Status current) {
        switch (current) {
            case LOADING: status.setText("Подготовка русского распознавания…"); break;
            case LISTENING: status.setText("Говори. Текст появится после паузы."); break;
            case PERMISSION_REQUIRED: status.setText("Разреши доступ к микрофону в настройках Android."); break;
            case UNAVAILABLE: status.setText("Микрофон или русский пакет распознавания недоступен."); break;
            default: status.setText("Микрофон остановлен."); break;
        }
    }
}
