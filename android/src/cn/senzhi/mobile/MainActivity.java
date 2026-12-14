package cn.senzhi.mobile;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.Locale;
import org.json.JSONObject;

public class MainActivity extends Activity implements LocationListener {
  private WebView web;
  private String base;
  private ValueCallback<Uri[]> fileCallback;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private LocationManager locations;
  private boolean locating = false;
  private String locationRequest;
  private final Runnable timeout = () -> complete(null, "定位超时，可重试或保留补位原因。");

  @SuppressLint("SetJavaScriptEnabled")
  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    getWindow().setStatusBarColor(Color.rgb(22, 68, 47));
    LinearLayout column = new LinearLayout(this);
    column.setOrientation(LinearLayout.VERTICAL);
    column.setBackgroundColor(Color.WHITE);
    LinearLayout bar = new LinearLayout(this);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setPadding(16, 3, 12, 3);
    TextView name = new TextView(this);
    name.setText("森知  /  移动工作台");
    name.setTextColor(Color.rgb(22, 68, 47));
    name.setTextSize(15);
    bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
    Button settings = new Button(this, null, android.R.attr.borderlessButtonStyle);
    settings.setText("连接设置");
    settings.setOnClickListener(v -> connection());
    bar.addView(settings);
    column.addView(bar);
    web = new WebView(this);
    column.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(column);
    locations = (LocationManager) getSystemService(LOCATION_SERVICE);
    base = getPreferences(0).getString("base", "http://127.0.0.1:18761");
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.getSettings().setAllowFileAccess(false);
    web.getSettings().setAllowContentAccess(false);
    web.addJavascriptInterface(new Device(), "SenzhiDevice");
    web.setWebViewClient(
        new WebViewClient() {
          @Override
          public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (trusted(u)) return false;
            if (r.isForMainFrame()
                && ("https".equals(u.getScheme()) || "http".equals(u.getScheme())))
              try {
                startActivity(new Intent(Intent.ACTION_VIEW, u));
              } catch (ActivityNotFoundException ignored) {
              }
            return true;
          }

          @Override
          public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame())
              Toast.makeText(MainActivity.this, "未连接课设服务，请检查电脑服务与连接地址。", Toast.LENGTH_LONG).show();
          }
        });
    web.setWebChromeClient(
        new WebChromeClient() {
          @Override
          public boolean onShowFileChooser(
              WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            // 根据表单选择图片或录音，普通发帖仍只选图片。
            String types = java.util.Arrays.toString(params.getAcceptTypes());
            if (types.contains("audio") && types.contains("image")) {
              i.setType("*/*");
              i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"image/*", "audio/*"});
            } else {
              i.setType(types.contains("audio") ? "audio/*" : "image/*");
            }
            try {
              startActivityForResult(i, 101);
            } catch (ActivityNotFoundException e) {
              fileCallback.onReceiveValue(null);
              fileCallback = null;
            }
            return true;
          }
        });
    web.loadUrl(base);
  }

  private boolean trusted(Uri uri) {
    if (uri == null) return false;
    Uri b = Uri.parse(base);
    return b.getScheme().equals(uri.getScheme())
        && b.getAuthority().equals(uri.getAuthority())
        && uri.getUserInfo() == null;
  }

  private boolean localHost(String h) {
    if (h == null) return false;
    if (h.equals("localhost")) return true;
    if (!h.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+")) return false;
    String[] parts = h.split("\\.");
    int[] n = new int[4];
    try {
      for (int i = 0; i < 4; i++) {
        n[i] = Integer.parseInt(parts[i]);
        if (n[i] > 255) return false;
      }
    } catch (NumberFormatException ex) {
      return false;
    }
    return n[0] == 127
        || n[0] == 10
        || (n[0] == 192 && n[1] == 168)
        || (n[0] == 172 && n[1] >= 16 && n[1] <= 31);
  }

  private void connection() {
    EditText input = new EditText(this);
    input.setSingleLine(true);
    input.setText(base);
    new AlertDialog.Builder(this)
        .setTitle("本机或局域网服务地址")
        .setMessage("USB 已做 adb reverse 时使用 127.0.0.1，标准安卓模拟器可用 10.0.2.2。")
        .setView(input)
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "连接",
            (d, w) -> {
              String s = input.getText().toString().trim();
              Uri u = Uri.parse(s);
              if (!("http".equals(u.getScheme()) || "https".equals(u.getScheme()))
                  || !localHost(u.getHost())
                  || u.getUserInfo() != null
                  || u.getQuery() != null
                  || u.getFragment() != null
                  || (u.getPath() != null && !u.getPath().isEmpty() && !u.getPath().equals("/"))) {
                Toast.makeText(this, "请输入本机或局域网的服务地址。", Toast.LENGTH_LONG).show();
                return;
              }
              if (locationRequest != null) complete(null, "连接地址已切换");
              base = u.getScheme() + "://" + u.getAuthority();
              getPreferences(0).edit().putString("base", base).apply();
              web.loadUrl(base);
            })
        .show();
  }

  public class Device {
    @JavascriptInterface
    public void requestLocation() {
      requestLocationFor("");
    }

    @JavascriptInterface
    public void requestLocationFor(String requestId) {
      if (requestId == null || requestId.length() > 64) return;
      runOnUiThread(
          () -> {
            if (!trusted(Uri.parse(web.getUrl() == null ? "" : web.getUrl()))) return;
            if (locationRequest != null) {
              sendLocation(requestId, null, "设备仍在定位，请稍后再试。");
              return;
            }
            locationRequest = requestId;
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
              requestPermissions(
                  new String[] {
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                  },
                  102);
            } else locate();
          });
    }
  }

  @SuppressLint("MissingPermission")
  private void locate() {
    if (locating || locationRequest == null) return;
    locating = true;
    boolean registered = false;
    for (String p : new String[] {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
      try {
        if (locations.isProviderEnabled(p)) {
          locations.requestLocationUpdates(p, 0, 0, this, Looper.getMainLooper());
          registered = true;
        }
      } catch (SecurityException | IllegalArgumentException ignored) {
      }
    }
    if (!registered) {
      complete(null, "请打开设备定位，或保留补位原因。");
      return;
    }
    handler.postDelayed(timeout, 15000);
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] perms, int[] result) {
    super.onRequestPermissionsResult(code, perms, result);
    if (code == 102) {
      for (int p : result)
        if (p == PackageManager.PERMISSION_GRANTED) {
          locate();
          return;
        }
      complete(null, "定位权限已拒绝，可手填并说明原因。");
    }
  }

  private void complete(Location loc, String error) {
    String requestId = locationRequest;
    locationRequest = null;
    locating = false;
    handler.removeCallbacks(timeout);
    try {
      locations.removeUpdates(this);
    } catch (SecurityException ignored) {
    }
    if (requestId != null) sendLocation(requestId, loc, error);
  }

  private void sendLocation(String requestId, Location loc, String error) {
    if (web == null || !trusted(Uri.parse(web.getUrl() == null ? "" : web.getUrl()))) return;
    String data =
        loc == null
            ? "{\"error\":" + JSONObject.quote(error) + "}"
            : String.format(
                Locale.US,
                "{\"lat\":%.8f,\"lng\":%.8f,\"accuracy\":%.2f}",
                loc.getLatitude(),
                loc.getLongitude(),
                loc.getAccuracy());
    web.evaluateJavascript(
        "if(window.senzhiLocationResult)window.senzhiLocationResult("
            + data
            + ","
            + JSONObject.quote(requestId)
            + ")",
        null);
  }

  @Override
  public void onLocationChanged(Location l) {
    if (locating && l != null && l.hasAccuracy()) complete(l, null);
  }

  @Override
  public void onProviderEnabled(String s) {}

  @Override
  public void onProviderDisabled(String s) {}

  @Override
  public void onStatusChanged(String p, int s, Bundle b) {}

  @Override
  protected void onActivityResult(int req, int result, Intent data) {
    super.onActivityResult(req, result, data);
    if (req == 101 && fileCallback != null) {
      fileCallback.onReceiveValue(
          result == RESULT_OK && data != null && data.getData() != null
              ? new Uri[] {data.getData()}
              : null);
      fileCallback = null;
    }
  }

  @Override
  public void onBackPressed() {
    if (web.canGoBack()) web.goBack();
    else super.onBackPressed();
  }

  @Override
  public void onDestroy() {
    handler.removeCallbacks(timeout);
    if (locations != null)
      try {
        locations.removeUpdates(this);
      } catch (SecurityException ignored) {
      }
    super.onDestroy();
  }
}
