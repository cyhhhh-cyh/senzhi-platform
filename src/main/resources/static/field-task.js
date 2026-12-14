// ============================================================
// 任务详情页：现场采集表单的坐标填充
// ============================================================
// 这个文件解决一个问题：队员在现场采集时，怎么把经纬度填进表单？
//
// 三种位置来源，对应三种填法（这是任务书要求的）：
//   GPS    —— 设备定位，由原生桥接提供，是唯一可能通过核验的来源
//   MANUAL —— 手工补位，用户自己填坐标，必须写明原因
//   DEMO   —— 教学模拟，用固定的演示坐标，答辩现场没有真设备时用
//
// 注意：前端只是「帮忙填数字」，真正判断定位是否通过的是后端
// FieldApi.visit() 里的四个条件。前端填什么都不能绕过核验，
// 因为来源和精度都要服务端重新判断。

// ------------------------------------------------------------
// gpsFill：请求设备定位，把结果填进表单
// ------------------------------------------------------------
// 移动端 App 的 WebView 提供原生定位桥接（window.SenzhiDevice），
// 桌面演示没有时提示改用教学坐标。
//
// 为什么要桥接而不是用浏览器的 navigator.geolocation？
// 因为 JSP 页面跑在 WebView 里，浏览器定位在 Android WebView 中经常被禁用，
// 而 App 有系统定位权限，由原生层拿完再回调给页面更可靠。
function gpsFill(form) {
  var device = window.SenzhiDevice;
  // 判断桥接是否存在：设备端注入过 window.SenzhiDevice 才能用
  if (device && device.requestLocation) {
    // 原生层拿到定位后，会调用这个全局回调函数把结果传回来。
    // 所以必须挂到 window 上，不能是局部变量，否则原生层找不到。
    window.senzhiLocationResult = function (data) {
      if (data.error) { alert("定位失败：" + data.error); return; }
      form.elements.lat.value = data.lat;
      form.elements.lng.value = data.lng;
      // 精度可能为空（有些设备不给），空字符串让后端判成「无有效精度」，
      // 从而进 EXCEPTION 走人工核验——这是正确的降级行为，不能默认填个假数字
      form.elements.accuracy.value = data.accuracy || "";
      // 来源标成 GPS。这是核验能否通过的关键字段：
      // 只有 GPS 来源才可能被判 VERIFIED，MANUAL 和 DEMO 一律进 EXCEPTION
      form.elements.source.value = "GPS";
    };
    // 通知原生层开始定位
    device.requestLocation();
  } else {
    // 桌面浏览器没有这个桥接，直接提示。
    // 答辩在电脑上演示时就会走这个分支，所以要准备「教学坐标」这条退路
    alert("当前环境没有设备定位，可在电脑上使用「教学坐标」模拟采集");
  }
}

// ------------------------------------------------------------
// demoFill：填充教学演示坐标
// ------------------------------------------------------------
// 答辩现场没有真设备，用这组固定坐标演示采集流程。
// 坐标必须落在作业区边界内，否则后端会以「超出边界」拒绝。
// 40.0014 / 116.3384 落在「林地样区」边界内
// （该区范围：纬度 40.0005~40.0035，经度 116.3375~116.3400）。
//
// 来源标成 DEMO 而不是 GPS，这是诚实标注：
// 教学模拟数据不能冒充实测，后端会判成 EXCEPTION，
// 然后由带队人人工核验通过——正好可以演示「例外核验」这条完整流程。
function demoFill(form) {
  form.elements.lat.value = "40.0014";
  form.elements.lng.value = "116.3384";
  form.elements.source.value = "DEMO";
}

// ------------------------------------------------------------
// 按钮绑定：用 data-* 属性而不是 onclick
// ------------------------------------------------------------
// 为什么不直接在 JSP 里写 onclick="gpsFill(this.form)"？
// 因为项目启用了 CSP（内容安全策略），内联事件会被浏览器拦截。
// 改成 data-fill-gps 这样的标记属性，由外部脚本统一绑定监听器，
// 这样 CSP 只需要放行同源脚本即可，安全性和可维护性都更好。
//
// button.form 能直接拿到按钮所属的表单，不用自己写 getElementById，
// 也不受表单 id 改名的影响。

// 「获取设备位置」按钮
for (const button of document.querySelectorAll("[data-fill-gps]")) {
  button.addEventListener("click", function () {
    gpsFill(button.form);
  });
}

// 「使用教学坐标」按钮
for (const button of document.querySelectorAll("[data-fill-demo]")) {
  button.addEventListener("click", function () {
    demoFill(button.form);
  });
}
