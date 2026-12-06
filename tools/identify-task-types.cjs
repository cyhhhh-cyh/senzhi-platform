// Run against a dedicated test database that can receive new observations.
// Usage: node tools/identify-task-types.cjs http://127.0.0.1:18762
const assert = require("node:assert/strict");
const path = require("node:path");
const { chromium } = require(process.env.SENZHI_PLAYWRIGHT || "playwright");

const taskTypes = ["GENERAL", "ANIMAL", "PLANT", "INDIVIDUAL", "COUNT"];

async function checkApi(api, base) {
  const observations = base + "/api/observations";
  const invalid = await api.post(observations, {
    form: { sample: "ginkgo", taskType: "UNKNOWN" },
  });
  assert.equal(invalid.status(), 400);
  assert.equal((await invalid.json()).message, "未知的任务类型");

  for (const taskType of [undefined, ...taskTypes]) {
    const form = { sample: "ginkgo" };
    if (taskType !== undefined) form.taskType = taskType;
    const expected = taskType ?? "GENERAL";
    const created = await api.post(observations, { form });
    assert.equal(created.status(), 200);
    const saved = await created.json();
    assert.equal(saved.task_type, expected);

    const detailUrl = observations + "/" + saved.id;
    const detail = await api.get(detailUrl);
    assert.equal(detail.status(), 200);
    assert.equal((await detail.json()).task_type, expected);

    if (taskType === "PLANT") {
      const requested = await api.post(detailUrl + "/request", {
        data: { note: "请核对物种" },
      });
      assert.equal(requested.status(), 200);
      const pending = await requested.json();
      assert.equal(pending.state_code, "PENDING");
      assert.equal(pending.task_type, "PLANT");
    }
  }
  console.log("PASS identification API accepts valid types, defaults to GENERAL, rejects unknown types, and preserves the type through review");
}

async function checkUpload(page, base, width, taskType, label) {
  await page.setViewportSize({ width, height: 860 });
  await page.goto(base + "/#home");
  await page.getByRole("button", { name: "上传照片", exact: true }).click();

  const select = page.locator('#upload-form select[name="taskType"]');
  const options = await select.locator("option").evaluateAll((items) => items.map((item) => item.value));
  assert.deepEqual(options, taskTypes);
  assert.equal(await select.inputValue(), "GENERAL");
  if (taskType) await select.selectOption(taskType);

  await page.locator("#photo-file").setInputFiles(path.resolve(__dirname, "../试传照片/银杏.jpg"));
  await page.getByRole("button", { name: "开始识别", exact: true }).click();

  const badge = page.locator(".page-head").getByText(label, { exact: true });
  await badge.waitFor();
  await page.reload();
  await badge.waitFor();
  console.log(`PASS ${taskType ?? "GENERAL"} badge is visible after reload at ${width}px`);
}

async function main() {
  const base = (process.argv[2] || "").replace(/\/$/, "");
  if (!base) throw new Error("Pass the URL of a dedicated test server");
  const launch = process.env.SENZHI_CHROME ? { executablePath: process.env.SENZHI_CHROME } : {};
  const browser = await chromium.launch({ ...launch, headless: true });
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(15000);
    await page.goto(base);
    await page.getByRole("button", { name: "上传照片", exact: true }).click();
    assert.equal(await page.locator('#upload-form select[name="taskType"]').count(), 0);

    const login = await page.request.post(base + "/api/session/login", {
      data: { username: "observer", password: "SenZhi2026!" },
    });
    assert.equal(login.status(), 200);
    await checkApi(page.request, base);

    await page.reload();
    await checkUpload(page, base, 1280, undefined, "通用识别");
    await checkUpload(page, base, 390, "PLANT", "植物识别");
  } finally {
    await browser.close();
  }
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
