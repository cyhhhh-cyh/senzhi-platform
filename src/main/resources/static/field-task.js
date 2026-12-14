// 移动端 App 的 WebView 提供原生定位桥接（window.SenzhiDevice），桌面演示没有时提示改用教学坐标
function gpsFill(form) {
  var device = window.SenzhiDevice;
  if (device && device.requestLocation) {
    window.senzhiLocationResult = function (data) {
      if (data.error) { alert("定位失败：" + data.error); return; }
      form.elements.lat.value = data.lat;
      form.elements.lng.value = data.lng;
      form.elements.accuracy.value = data.accuracy || "";
      form.elements.source.value = "GPS";
    };
    device.requestLocation();
  } else {
    alert("当前环境没有设备定位，可在电脑上使用「教学坐标」模拟采集");
  }
}
function demoFill(form) {
  form.elements.lat.value = "40.0014";
  form.elements.lng.value = "116.3384";
  form.elements.source.value = "DEMO";
}

for (const button of document.querySelectorAll("[data-fill-gps]")) {
  button.addEventListener("click", function () {
    gpsFill(button.form);
  });
}

for (const button of document.querySelectorAll("[data-fill-demo]")) {
  button.addEventListener("click", function () {
    demoFill(button.form);
  });
}
