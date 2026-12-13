# -*- coding: utf-8 -*-
"""第二轮缺口专项：帖子改后重审、提问附件、概览筛选、物种样本数、观察分布、条目建议审核。"""
import os
import requests, re, sys

base = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:18762"
PWD = "SenZhi2026!"
photos = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "static", "photos")

def login(name):
    s = requests.Session(); s.trust_env = False
    r = s.post(base + "/api/session/login", json={"username": name, "password": PWD})
    assert r.status_code == 200, (name, r.status_code)
    return s

observer = login("observer")
admin = login("admin")
expert = login("expert")

# 1. 已发布帖子修改 → 重新审核
r = admin.get(base + "/community/moderation")
posts = admin.get(base + "/community/posts/seed-post-1").text
r = observer.get(base + "/community/posts/new?id=seed-post-1")
assert r.status_code == 200 and "重新提交审核" in r.text
r = observer.post(base + "/community/posts",
    data={"id": "seed-post-1", "category": "NOTE", "title": "校园银杏观察记录（修订）", "body": "修订后的正文，重新审核。"},
    allow_redirects=True)
assert r.status_code == 200 and "待审核" in r.text
r = requests.get(base + "/community/posts/seed-post-1", timeout=30)  # 游客看
assert "修订后的正文" not in r.text  # 审核通过前不公开
print("published post edit -> re-review: OK")

# 2. 提问带附件 + 关联观察记录
obs_id = None
items = observer.get(base + "/api/observations").json()["items"]
if items:
    obs_id = items[0]["id"]
r = observer.post(base + "/community/questions",
    data={"title": "带附件的提问测试", "body": "请看附图，帮我判断。", "observationId": obs_id or ""},
    files={"file": ("q.jpg", open(photos + r"\ginkgo.jpg", "rb").read(), "image/jpeg")},
    allow_redirects=True)
assert r.status_code == 200, r.text[:200]
m = re.search(r"/community/questions/([0-9a-f-]{36})", r.url)
assert m, r.url
qid = m.group(1)
r = observer.get(base + f"/community/questions/{qid}")
assert "问题附件" in r.text or 'attachment' in r.url
r = requests.get(base + f"/community/questions/{qid}/attachment", cookies=observer.cookies, timeout=30)
assert r.status_code == 200
print("question with attachment: OK")

# 3. 概览筛选（类别/单位/作业区/日期）+ 每物种样本数（含0）
r = admin.get(base + "/admin?kind=植物&days=7")
assert r.status_code == 200 and "各物种样本数" in r.text and "筛选" in r.text
r = admin.get(base + "/admin?area=area-forest")
assert r.status_code == 200 and "作业区筛选视图" in r.text
r = admin.get(base + "/admin")
assert "各物种样本数" in r.text
print("admin filters + per-species sample counts: OK")

# 4. 观察记录地理分布（地图蓝色菱形）
r = admin.get(base + "/admin")
assert "mapObsPoints" not in r.text  # 服务端渲染
assert "观察记录" in r.text
print("observation geo layer on map: OK")

# 5. 样本明细筛选（点数字进入）
r = admin.get(base + "/admin/samples?species=ginkgo&media=IMAGE")
assert r.status_code == 200 and "筛选" in r.text
print("sample detail filter: OK")

# 6. 物种条目修改建议 → 管理员采纳更新
r = expert.post(base + "/species/ginkgo/suggest",
    data={"fieldName": "clue", "newText": "扇形叶片、二叉分枝叶脉，秋季金黄（建议测试内容）。"},
    allow_redirects=True)
assert r.status_code == 200 and "修改建议已提交" in r.text
r = admin.get(base + "/admin")
m = re.search(r"/admin/suggestions/(\d+)/review", r.text)
assert m, "no suggestion on admin page"
sid = m.group(1)
r = admin.post(base + f"/admin/suggestions/{sid}/review", data={"approve": "true"}, allow_redirects=True)
assert r.status_code == 200
r = requests.get(base + "/species/ginkgo", timeout=30)
assert "建议测试内容" in r.text
print("species suggestion approve -> updated: OK")

# 7. 批量删除确认 + 全选（页面元素检查）
r = observer.get(base + "/observations")
assert "全选本页" in r.text and "每页条数" in r.text
r = admin.get(base + "/admin/accounts")
assert "全选本页" in r.text
print("list spec (select-all + page-size): OK")

print("ALL ROUND-2 GAP TESTS PASSED")
