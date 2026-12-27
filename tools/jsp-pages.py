# -*- coding: utf-8 -*-
"""JSP 页面全流程回归：对运行中的服务逐页验证（建议用独立测试库）。"""
import os
import requests, re, sys

base = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:18762"
PWD = "SenZhi2026!"
photos = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "static", "photos")

def S():
    s = requests.Session(); s.trust_env = False; return s

def login(name):
    s = S()
    r = s.post(base + "/api/session/login", json={"username": name, "password": PWD})
    assert r.status_code == 200, (name, r.status_code, r.text[:200])
    return s

def get(s, path, mark=None):
    r = s.get(base + path, timeout=30, allow_redirects=True)
    assert r.status_code == 200, (path, r.status_code, r.text[:200])
    if mark is not None:
        assert mark in r.text, (path, "mark not found:", mark)
    return r

# ============ 首页 ============
g = S()
get(g, "/", "野生动植物识别")
get(g, "/login", "登录")
get(g, "/credits", "数据来源")
get(g, "/taxonomy", "分类目录")
get(g, "/species", "物种图鉴")
get(g, "/knowledge", "知识关系图谱")
print("home/login/species/taxonomy/knowledge: OK")

# 游客试用识别
r = g.post(base + "/try", data={"sample": "ginkgo"}, allow_redirects=True)
assert r.status_code == 200 and "银杏" in r.text, "guest trial"
print("guest trial: OK")

# 登录
s = S()
r = s.post(base + "/login", data={"username": "observer", "password": PWD}, allow_redirects=True)
assert r.status_code == 200 and "欢迎回来" in r.text
print("form login: OK")

# 物种详情 + 收藏 + 上传样本
r = get(s, "/species/ginkgo", "识别要点")
r = s.post(base + "/species/ginkgo/favorite", allow_redirects=True)
assert r.status_code == 200
r = get(s, "/favorites", "ginkgo")
print("species detail + favorite: OK")

r = s.post(base + "/species/ginkgo/sample",
    data={"media": "IMAGE", "source": "录入"},
    files={"file": ("sample.jpg", open(photos + r"\ginkgo.jpg", "rb").read(), "image/jpeg")},
    allow_redirects=True)
assert r.status_code == 200 and "样本已上传" in r.text
print("species sample upload: OK")

# ============ 我的观察 + 详情 + 复核闭环 ============
r = s.post(base + "/identify/tasks", data={"taskType": "PLANT", "note": "JSP观察流程"},
    files={"file": ("c.jpg", open(photos + r"\ginkgo.jpg", "rb").read(), "image/jpeg")}, allow_redirects=True)
m = re.search(r"/identify/tasks/([0-9a-f-]{36})", r.url)
assert m, r.url
tid = m.group(1)
s.post(base + f"/identify/tasks/{tid}/run", allow_redirects=True)
r = s.post(base + f"/identify/tasks/{tid}/save", allow_redirects=True)
assert r.status_code == 200 and "/review" in r.url
print("identify -> save observation: OK")

r = get(s, "/observations", "我的观察")
r = s.post(base + f"/identify/tasks/{tid}/review/request", data={"note": "请确认"}, allow_redirects=True)
assert r.status_code == 200
print("records list + request review: OK")

expert = login("expert")
r = get(expert, "/expert", "专家复核队列")
print("expert queue page: OK")

# ============ 调查任务全流程 ============
manager = login("manager")
r = manager.post(base + "/field/tasks",
    data={"title": "JSP 走查任务", "areaId": "area-forest", "subAreaId": "", "taskMode": "GROUND", "note": "JSP 流程验证",
          "points": "林缘入口,40.0014,116.3384,80\n水岸步道,40.0021,116.3393,80"},
    allow_redirects=True)
assert r.status_code == 200, (r.status_code, r.text[:300])
m = re.search(r"/field/tasks/([0-9a-f-]{36})", r.url)
assert m, r.url
task = m.group(1)
assert "待接收" in r.text
print("field task create: OK", task)

ranger = login("ranger")
r = get(ranger, "/field", "调查任务")
ranger.post(base + f"/field/tasks/{task}/start", allow_redirects=True)
r = get(ranger, f"/field/tasks/{task}", "计划点")
m2 = re.findall(r"/field/tasks/" + task + r"/points/([0-9a-f-]{36})/visit", r.text)
assert len(m2) >= 2, "no visit forms"
for point in m2:
    r = ranger.post(base + f"/field/tasks/{task}/points/{point}/visit",
        data={"source": "DEMO", "lat": "40.0014", "lng": "116.3384", "note": "教学模拟定位",
              "fixReason": "教学模拟定位（课堂坐标）"},
        files={"file": ("f.jpg", open(photos + r"\lotus.jpg", "rb").read(), "image/jpeg")},
        allow_redirects=True)
    assert r.status_code == 200 and "EXCEPTION" in r.text
print("field visits (EXCEPTION): OK")

r = manager.get(base + f"/field/tasks/{task}")
for point in m2:
    r = manager.post(base + f"/field/tasks/{task}/points/{point}/approve",
        data={"note": "核对来源，接受本次教学补位。", "visitId": ""}, allow_redirects=True)
    if r.status_code != 200:
        print("APPROVE FAIL:", r.status_code, r.text[:300])
    assert r.status_code == 200
r = ranger.post(base + f"/field/tasks/{task}/submit", allow_redirects=True)
assert r.status_code == 200
r = manager.post(base + f"/field/tasks/{task}/review", data={"result": "DONE", "note": "资料齐全"}, allow_redirects=True)
assert r.status_code == 200 and "验收通过" in r.text
print("approve -> submit -> review DONE: OK")

r = manager.get(base + f"/field/tasks/{task}/export")
assert r.status_code == 200 and "WGS84" in r.content.decode("utf-8-sig")
print("CSV export: OK")

# 作业区建档 + 归档
r = manager.post(base + "/field/areas",
    data={"name": "JSP 作业区", "habitat": "样地", "type": "rect",
          "lat1": "40.0010", "lng1": "116.3380", "lat2": "40.0020", "lng2": "116.3390",
          "centerLat": "40.0015", "centerLng": "116.3385"},
    allow_redirects=True)
assert r.status_code == 200 and "JSP 作业区" in r.text
print("area create: OK")

# ============ 智能问答 ============
r = s.post(base + "/qa/ask", data={"question": "如何提交有效的野外观察记录？"}, allow_redirects=True)
assert r.status_code == 200 and "回答" in r.text
print("qa ask: OK")

# ============ 管理员 ============
admin = login("admin")
r = get(admin, "/admin", "管理员概览")
r = get(admin, "/admin/accounts", "账号管理")
r = get(admin, "/admin/samples", "样本管理")
r = get(admin, "/admin/species", "物种档案管理")
r = get(admin, "/admin/db", "数据库浏览")
print("admin pages: OK")

r = admin.post(base + "/admin/accounts/observer/toggle", data={"disable": "true"}, allow_redirects=True)
assert r.status_code == 200
r = admin.post(base + "/admin/accounts/observer/toggle", data={"disable": "false"}, allow_redirects=True)
assert r.status_code == 200
print("account toggle: OK")

# ============ 退出 ============
r = s.post(base + "/logout", allow_redirects=True)
assert r.status_code == 200 and "登录" in r.text
print("logout: OK")

print("ALL JSP PAGE TESTS PASSED")
