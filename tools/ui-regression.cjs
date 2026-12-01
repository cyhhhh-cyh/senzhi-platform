// Run against a dedicated test database. The browser uploads photos and creates a two-point task.
const assert = require("node:assert/strict");
const path = require("node:path");
const { chromium } = require(process.env.SENZHI_PLAYWRIGHT || "playwright");

async function exercise(page, base) {
  const failures = [];
  function check(condition, label) {
    console.log((condition ? "PASS " : "FAIL ") + label);
    if (!condition) failures.push(label);
  }

  await page.goto(base);
  const sample = path.resolve(__dirname, "../试传照片/普通翠鸟.jpg");
  let allowSeed;
  const gate = new Promise((resolve) => {
    allowSeed = resolve;
  });
  await page.route("**/challenge/seed.jpg", async (route) => {
    if (route.request().resourceType() === "fetch") await gate;
    await route.continue();
  });
  await page.getByRole("button", { name: "上传照片", exact: true }).click();
  await page.getByRole("button", { name: "种子特写" }).click();
  await page.locator("#photo-file").setInputFiles(sample);
  allowSeed();
  await page.waitForLoadState("networkidle");
  await page.getByRole("button", { name: "以观察者身份识别" }).click();
  const first = page.locator(".cand .names strong").first();
  await first.waitFor();
  check((await first.textContent()) === "普通翠鸟", "the last chosen photo is the one classified");

  // Set up a real assigned task, then exercise the same forms a field worker uses.
  const api = page.request;
  const login = async (username) => {
    const response = await api.post(base + "/api/session/login", { data: { username, password: "SenZhi2026!" } });
    assert.equal(response.status(), 200);
  };
  await login("manager");
  const created = await api.post(base + "/api/field/tasks", {
    data: {
      title: "浏览器采集回归",
      area: "教学区",
      points: [
        { name: "林缘", lat: 30, lng: 118, radius: 80 },
        { name: "水岸", lat: 31, lng: 119, radius: 80 },
      ],
    },
  });
  assert.equal(created.status(), 200);
  const task = (await created.json()).id;
  await login("ranger");
  await page.goto(base + "/#task/" + task);
  await page.reload();
  await page.getByRole("button", { name: "接单并开始走查" }).click();
  const capture = page.getByRole("button", { name: "采集这个点" });
  const close = () => page.getByRole("button", { name: "关闭", exact: true }).click();
  const form = page.locator("#visit-form");
  await page.evaluate(() => {
    // The test controls when an ordinary successful device fix arrives.
    Object.defineProperty(navigator, "geolocation", {
      configurable: true,
      value: {
        getCurrentPosition(success) {
          window.finishTestLocation = () => success({ coords: { latitude: 32, longitude: 117, accuracy: 5 } });
        },
      },
    });
  });
  async function finishLocation() {
    await page.evaluate(async () => {
      window.finishTestLocation();
      await new Promise(requestAnimationFrame);
    });
  }

  await capture.first().click();
  await page.getByRole("button", { name: "获取设备位置" }).click();
  await page.getByRole("button", { name: "使用教学坐标" }).click();
  await finishLocation();
  check(
    (await form.locator("[name=source]").inputValue()) === "DEMO" &&
      (await form.locator("[name=lat]").inputValue()) === "30",
    "a late GPS fix preserves a newer coordinate choice",
  );

  const sampleBox = form.locator("[name=useSample]");
  const fileBox = form.locator("[name=file]");
  await sampleBox.check();
  await fileBox.setInputFiles(sample);
  check(!(await sampleBox.isChecked()), "choosing a field photo deselects the teaching sample");
  await sampleBox.check();
  check(
    (await fileBox.evaluate((el) => el.files.length)) === 0,
    "choosing the teaching sample clears the previous field photo",
  );
  await close();

  await capture.first().click();
  await page.getByRole("button", { name: "获取设备位置" }).click();
  await close();
  await capture.nth(1).click();
  await finishLocation();
  check(
    (await form.locator("[name=lat]").inputValue()) === "" &&
      (await form.locator("[name=source]").inputValue()) === "MANUAL",
    "a closed point cannot fill a different point",
  );

  await page.evaluate(() => {
    window.SenzhiDevice = {
      requestLocation() {},
      requestLocationFor(id) {
        window.testNativeId = id;
      },
    };
  });
  await page.getByRole("button", { name: "获取设备位置" }).click();
  await page.evaluate(() => window.senzhiLocationResult({ lat: 12, lng: 118, accuracy: 5 }, "previous"));
  check((await form.locator("[name=lat]").inputValue()) === "", "the Android bridge ignores a stale request ID");
  await page.evaluate(() => window.senzhiLocationResult({ lat: 31, lng: 119, accuracy: 8 }, window.testNativeId));
  check(
    (await form.locator("[name=lat]").inputValue()) === "31" &&
      (await form.locator("[name=source]").inputValue()) === "GPS",
    "the matching Android fix reaches the open form",
  );
  assert.deepEqual(failures, []);
}

(async () => {
  const base = (process.argv[2] || "").replace(/\/$/, "");
  if (!base) throw new Error("Pass the URL of a dedicated test server");
  const launch = process.env.SENZHI_CHROME ? { executablePath: process.env.SENZHI_CHROME } : {};
  const browser = await chromium.launch({ ...launch, headless: true });
  try {
    await exercise(await browser.newPage(), base);
  } finally {
    await browser.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
