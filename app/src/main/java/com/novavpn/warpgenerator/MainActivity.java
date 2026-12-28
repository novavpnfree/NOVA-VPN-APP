package com.novavpn.warpgenerator;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;
import android.util.Base64;

public class MainActivity extends Activity {
    private static final String WARP_REGISTER_URL = "https://api.cloudflareclient.com/v0a737/reg";
    private static final int CREATE_FILE_REQUEST = 4102;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private CheckBox termsCheckBox;
    private Button generateButton;
    private ProgressBar progressBar;
    private TextView statusText;
    private LinearLayout resultCard;
    private TextView configText;
    private String generatedConfig = "";

    private static final int BG = Color.rgb(9, 8, 18);
    private static final int CARD = Color.rgb(22, 19, 36);
    private static final int CARD_DARK = Color.rgb(15, 13, 26);
    private static final int PURPLE = Color.rgb(167, 139, 250);
    private static final int WHITE = Color.rgb(245, 243, 255);
    private static final int MUTED = Color.rgb(169, 163, 190);
    private static final int BORDER = Color.rgb(52, 44, 76);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(24), dp(22), dp(28));
        scroll.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView brand = text("NOVA  /  WARP", 14, WHITE);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(brand, new LinearLayout.LayoutParams(0, dp(36), 1));

        TextView beta = text("BETA", 11, PURPLE);
        beta.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        beta.setGravity(Gravity.CENTER);
        beta.setPadding(dp(13), dp(5), dp(13), dp(5));
        beta.setBackground(shape(CARD, BORDER, 30));
        header.addView(beta);
        page.addView(header);

        addGap(page, 30);

        TextView heading = text("Генератор WARP", 31, WHITE);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        page.addView(heading);

        TextView subtitle = text(
                "Создай персональный WireGuard-конфиг Cloudflare WARP прямо на Android.",
                15, MUTED);
        subtitle.setLineSpacing(dp(4), 1f);
        addView(page, subtitle, 0, 0, 0, 20);

        LinearLayout infoCard = card();
        TextView infoTitle = text("ПАРАМЕТРЫ КОНФИГУРАЦИИ", 11, PURPLE);
        infoTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        infoCard.addView(infoTitle);
        addGap(infoCard, 14);
        addInfoRow(infoCard, "Сервис", "Cloudflare WARP Free");
        addInfoRow(infoCard, "Протокол", "WireGuard");
        addInfoRow(infoCard, "DNS", "1.1.1.1 / 1.0.0.1");
        addInfoRow(infoCard, "MTU", "1280");
        addCard(page, infoCard);

        LinearLayout consentCard = card();
        TextView consentTitle = text("Перед генерацией", 16, WHITE);
        consentTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        consentCard.addView(consentTitle);

        termsCheckBox = new CheckBox(this);
        termsCheckBox.setText("Я прочитал(а) и принимаю Условия использования Cloudflare");
        termsCheckBox.setTextColor(WHITE);
        termsCheckBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        termsCheckBox.setButtonTintList(ColorStateList.valueOf(PURPLE));
        termsCheckBox.setPadding(0, dp(7), 0, dp(3));
        consentCard.addView(termsCheckBox);

        TextView termsLink = text("Открыть Условия Cloudflare", 12, PURPLE);
        termsLink.setPadding(0, dp(4), 0, 0);
        termsLink.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.cloudflare.com/application/terms/")));
            } catch (Exception e) {
                Toast.makeText(this, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show();
            }
        });
        consentCard.addView(termsLink);
        addCard(page, consentCard);

        generateButton = new Button(this);
        generateButton.setText("Сгенерировать конфигурацию");
        generateButton.setAllCaps(false);
        generateButton.setTextColor(Color.WHITE);
        generateButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        generateButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        generateButton.setPadding(dp(18), dp(12), dp(18), dp(12));
        generateButton.setBackground(shape(Color.rgb(112, 76, 205), Color.rgb(112, 76, 205), 18));
        generateButton.setEnabled(false);
        generateButton.setAlpha(0.48f);
        addView(page, generateButton, 0, 0, 0, 12);

        termsCheckBox.setOnCheckedChangeListener((buttonView, checked) -> {
            generateButton.setEnabled(checked);
            generateButton.setAlpha(checked ? 1f : 0.48f);
        });

        LinearLayout statusCard = card();
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(PURPLE));
        progressBar.setVisibility(View.GONE);
        statusRow.addView(progressBar, new LinearLayout.LayoutParams(dp(34), dp(4)));
        statusText = text("Ожидание подтверждения условий", 13, MUTED);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        statusParams.leftMargin = dp(10);
        statusRow.addView(statusText, statusParams);
        statusCard.addView(statusRow);
        addCard(page, statusCard);

        resultCard = card();
        resultCard.setVisibility(View.GONE);

        TextView resultTitle = text("КОНФИГУРАЦИЯ ГОТОВА", 11, PURPLE);
        resultTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        resultCard.addView(resultTitle);
        addGap(resultCard, 12);

        configText = text("", 11, WHITE);
        configText.setTypeface(Typeface.MONOSPACE);
        configText.setTextIsSelectable(true);
        configText.setPadding(dp(12), dp(12), dp(12), dp(12));
        configText.setBackground(shape(CARD_DARK, BORDER, 12));
        resultCard.addView(configText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(13), 0, 0);

        Button copyButton = secondaryButton("Копировать");
        Button saveButton = secondaryButton("Сохранить .conf");
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        actionParams.rightMargin = dp(6);
        actions.addView(copyButton, actionParams);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        saveParams.leftMargin = dp(6);
        actions.addView(saveButton, saveParams);
        resultCard.addView(actions);

        copyButton.setOnClickListener(v -> copyConfig());
        saveButton.setOnClickListener(v -> saveConfig());
        addCard(page, resultCard);

        addGap(page, 12);
        TextView note = text(
                "Приложение только создаёт файл конфигурации. Для подключения импортируй .conf в совместимый WireGuard-клиент. Сгенерированный конфиг содержит приватный ключ — не отправляй его посторонним.",
                12, MUTED);
        note.setLineSpacing(dp(3), 1f);
        page.addView(note);

        addGap(page, 18);
        TextView footer = text("NOVA VPN  •  WARP GENERATOR", 10, Color.rgb(105, 98, 128));
        footer.setGravity(Gravity.CENTER);
        page.addView(footer);

        generateButton.setOnClickListener(v -> startGeneration());
        setContentView(scroll);
    }

    private void startGeneration() {
        if (!termsCheckBox.isChecked() || !generateButton.isEnabled()) {
            return;
        }

        generateButton.setEnabled(false);
        progressBar.setVisibility(View.VISIBLE);
        resultCard.setVisibility(View.GONE);
        setStatus("Создаю ключи WireGuard…", MUTED);

        executor.execute(() -> {
            try {
                mainHandler.post(() -> setStatus("Регистрирую устройство в Cloudflare…", MUTED));
                String config = createWarpConfig();

                mainHandler.post(() -> {
                    generatedConfig = config;
                    configText.setText(config);
                    resultCard.setVisibility(View.VISIBLE);
                    progressBar.setVisibility(View.GONE);
                    generateButton.setEnabled(termsCheckBox.isChecked());
                    setStatus("Готово. Конфигурация создана.", Color.rgb(134, 220, 170));
                });
            } catch (Exception e) {
                String message = e.getMessage();
                if (message == null || message.trim().isEmpty()) {
                    message = "Не удалось создать конфигурацию. Проверь интернет и попробуй ещё раз.";
                }
                final String error = message;
                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    generateButton.setEnabled(termsCheckBox.isChecked());
                    setStatus(error, Color.rgb(255, 139, 150));
                });
            }
        });
    }

    private String createWarpConfig() throws Exception {
        X25519PrivateKeyParameters privateKey =
                new X25519PrivateKeyParameters(new java.security.SecureRandom());
        String privateKeyBase64 = Base64.encodeToString(privateKey.getEncoded(), Base64.NO_WRAP);
        String publicKeyBase64 = Base64.encodeToString(
                privateKey.generatePublicKey().getEncoded(), Base64.NO_WRAP);

        SimpleDateFormat tosDate = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        tosDate.setTimeZone(TimeZone.getTimeZone("UTC"));

        JSONObject request = new JSONObject();
        request.put("key", publicKeyBase64);
        request.put("install_id", "");
        request.put("warp_enabled", true);
        request.put("tos", tosDate.format(new Date()));
        request.put("type", "Android");
        request.put("locale", Locale.getDefault().toString());
        request.put("name", "NOVA WARP Android");
        request.put("model", (Build.MANUFACTURER + " " + Build.MODEL).trim());

        HttpsURLConnection connection = (HttpsURLConnection)
                new URL(WARP_REGISTER_URL).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(20000);
        connection.setUseCaches(false);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "NOVA-WARP-Generator-Android/1.0");

        String responseBody;
        int responseCode;
        try {
            byte[] requestBytes = request.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(requestBytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(requestBytes);
                output.flush();
            }

            responseCode = connection.getResponseCode();
            InputStream responseStream = responseCode >= 200 && responseCode < 300
                    ? connection.getInputStream() : connection.getErrorStream();

            if (responseStream == null) {
                responseBody = "";
            } else {
                try (InputStream input = responseStream;
                     ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                    byte[] data = new byte[4096];
                    int count;
                    while ((count = input.read(data)) != -1) {
                        buffer.write(data, 0, count);
                        if (buffer.size() > 1024 * 1024) {
                            throw new IOException("Ответ сервера слишком большой.");
                        }
                    }
                    responseBody = buffer.toString("UTF-8");
                }
            }
        } finally {
            connection.disconnect();
        }

        if (responseCode < 200 || responseCode >= 300) {
            throw new IOException(formatApiError(responseCode, responseBody));
        }

        JSONObject registration = new JSONObject(responseBody);
        JSONObject config = registration.getJSONObject("config");
        JSONObject addresses = config.getJSONObject("interface").getJSONObject("addresses");
        JSONArray peers = config.getJSONArray("peers");

        if (peers.length() == 0) {
            throw new IOException("Cloudflare не вернул адрес сервера.");
        }

        JSONObject peer = peers.getJSONObject(0);
        JSONObject endpointData = peer.getJSONObject("endpoint");

        String ipv4 = addresses.optString("v4", "");
        String ipv6 = addresses.optString("v6", "");
        String serverKey = peer.optString("public_key", "");
        String endpoint = endpointData.optString("host", "");

        if (ipv4.isEmpty() || serverKey.isEmpty()) {
            throw new IOException("Ответ Cloudflare неполный: нет IP-адреса или ключа сервера.");
        }

        if (endpoint.isEmpty()) {
            String endpointIp = endpointData.optString("v4", "");
            JSONArray ports = endpointData.optJSONArray("ports");
            String port = (ports != null && ports.length() > 0)
                    ? String.valueOf(ports.opt(0)) : "2408";
            if (!endpointIp.isEmpty()) {
                endpoint = endpointIp + ":" + port;
            }
        }

        if (endpoint.isEmpty()) {
            throw new IOException("Cloudflare не вернул адрес подключения.");
        }

        StringBuilder addressLine = new StringBuilder(withPrefix(ipv4, 32));
        if (!ipv6.isEmpty() && !"null".equals(ipv6)) {
            addressLine.append(", ").append(withPrefix(ipv6, 128));
        }

        return "[Interface]\n"
                + "PrivateKey = " + privateKeyBase64 + "\n"
                + "Address = " + addressLine + "\n"
                + "DNS = 1.1.1.1, 1.0.0.1\n"
                + "MTU = 1280\n\n"
                + "[Peer]\n"
                + "PublicKey = " + serverKey + "\n"
                + "AllowedIPs = 0.0.0.0/0, ::/0\n"
                + "Endpoint = " + endpoint + "\n";
    }

    private String withPrefix(String address, int prefix) {
        String value = address.trim();
        return value.contains("/") ? value : value + "/" + prefix;
    }

    private String formatApiError(int code, String body) {
        String detail = "";
        try {
            JSONObject error = new JSONObject(body);
            JSONArray errors = error.optJSONArray("errors");
            if (errors != null && errors.length() > 0) {
                JSONObject first = errors.optJSONObject(0);
                if (first != null) {
                    detail = first.optString("message", "");
                }
            }
            if (detail.isEmpty()) {
                detail = error.optString("message", "");
            }
        } catch (Exception ignored) {
            // The server may return a non-JSON error page.
        }

        if (detail == null || detail.trim().isEmpty()) {
            detail = "сервер отклонил запрос";
        }
        detail = detail.replace('\n', ' ').replace('\r', ' ').trim();
        if (detail.length() > 180) {
            detail = detail.substring(0, 180) + "…";
        }
        return "Ошибка Cloudflare (HTTP " + code + "): " + detail;
    }

    private void copyConfig() {
        if (generatedConfig.isEmpty()) {
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("NOVA WARP config", generatedConfig));
        Toast.makeText(this, "Конфигурация скопирована", Toast.LENGTH_SHORT).show();
    }

    private void saveConfig() {
        if (generatedConfig.isEmpty()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "NOVA-WARP.conf");
        startActivityForResult(intent, CREATE_FILE_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CREATE_FILE_REQUEST && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                if (output == null) {
                    throw new IOException("Не удалось открыть файл для записи.");
                }
                output.write(generatedConfig.getBytes(StandardCharsets.UTF_8));
                output.flush();
                Toast.makeText(this, "Файл NOVA-WARP.conf сохранён", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Ошибка сохранения: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void setStatus(String message, int color) {
        statusText.setText(message);
        statusText.setTextColor(color);
    }

    private void addInfoRow(LinearLayout parent, String name, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView left = text(name, 13, MUTED);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView right = text(value, 13, WHITE);
        right.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        row.addView(right);

        parent.addView(row);
        addGap(parent, 10);
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(17), dp(17), dp(17), dp(17));
        box.setBackground(shape(CARD, BORDER, 18));
        return box;
    }

    private void addCard(LinearLayout parent, View card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        params.bottomMargin = dp(4);
        parent.addView(card, params);
    }

    private void addView(LinearLayout parent, View child, int left, int top,
                         int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        parent.addView(child, params);
    }

    private void addGap(LinearLayout parent, int height) {
        View gap = new View(this);
        parent.addView(gap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(height)));
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        return view;
    }

    private Button secondaryButton(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        button.setTextColor(WHITE);
        button.setPadding(dp(5), dp(8), dp(5), dp(8));
        button.setBackground(shape(Color.rgb(37, 31, 57), BORDER, 12));
        return button;
    }

    private GradientDrawable shape(int color, int strokeColor, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
