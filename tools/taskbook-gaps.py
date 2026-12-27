# -*- coding: utf-8 -*-
"""任务书缺口专项验证：作业区联动、边界校验、拒收/重分派/取消、找回密码、分区、物种详情。"""
import requests, re, sys

base = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:18762"
PWD = "SenZhi2026!"

def login(name):
    s = requests.Session(); s.trust_env = False
    r = s.post(base + "/api/session/login", json={"username": name, "password": PWD})
    assert r.status_code == 200, (name, r.status_code, r.text[:200])
    return s

manager = login("manager")
ranger = login("ranger")
admin = login("admin")

# 1. 管理员概览点击作业区联动
r = admin.get(base + "/admin?area=area-forest")
assert r.status_code == 200 and "作业区筛选视图" in r.text and "林地样区" in r.text
assert "校园林地两点走查" in r.text
print("admin area filter: OK")

# 2. 点位超出作业区边界 → 拒绝发布
r = manager.post(base + "/field/tasks",
    data={"title": "越界任务", "areaId": "area-forest", "subAreaId": "", "taskMode": "GROUND",
          "note": "x", "points": "界外点,39.9990,116.3300,80"},
    allow_redirects=True)
assert "超出作业区边界" in r.text, r.text[:300]
print("out-of-boundary point rejected: OK")

# 3. 点位超出分区边界 → 拒绝
r = manager.post(base + "/field/tasks",
    data={"title": "越分区任务", "areaId": "area-forest", "subAreaId": "sub-west", "taskMode": "GROUND",
          "note": "x", "points": "东岸点,40.0021,116.3393,80"},
    allow_redirects=True)
assert "超出分区边界" in r.text, r.text[:300]
print("out-of-subarea point rejected: OK")

# 4. 拒收 → 重分派 → 取消 流程
r = manager.post(base + "/field/tasks",
    data={"title": "拒收流程任务", "areaId": "area-forest", "subAreaId": "", "taskMode": "GROUND",
          "note": "x", "points": "点A,40.0014,116.3384,80"},
    allow_redirects=True)
m = re.search(r"/field/tasks/([0-9a-f-]{36})", r.url)
assert m, r.url
tid = m.group(1)
r = ranger.post(base + f"/field/tasks/{tid}/reject", data={"note": "时间冲突无法执行"}, allow_redirects=True)
assert r.status_code == 200 and "已拒收" in r.text
r = manager.get(base + f"/field/tasks/{tid}")
assert "重新分派" in r.text
r = manager.post(base + f"/field/tasks/{tid}/reassign", data={"workerId": "ranger"}, allow_redirects=True)
assert r.status_code == 200 and "重新分派" in r.text
r = manager.post(base + f"/field/tasks/{tid}/cancel", data={"note": "课程演示结束"}, allow_redirects=True)
assert r.status_code == 200 and "已取消" in r.text
print("reject/reassign/cancel flow: OK")

# 5. 新建分区（顶点在父区内）成功 + 顶点越界被拒
r = manager.post(base + "/field/subareas",
    data={"name": "北侧备用区", "areaId": "area-forest", "type": "rect", "code": "N1",
          "lat1": "40.0010", "lng1": "116.3376", "lat2": "40.0016", "lng2": "116.3386",
          "confirmOverlap": "true"},
    allow_redirects=True)
assert r.status_code == 200 and "分区已建档" in r.text
r = manager.post(base + "/field/subareas",
    data={"name": "越界分区", "areaId": "area-forest", "type": "rect", "code": "N2",
          "lat1": "40.0010", "lng1": "116.3376", "lat2": "40.0999", "lng2": "116.3386"},
    allow_redirects=True)
assert "超出父作业区边界" in r.text, r.text[:300]
print("subarea create + containment check: OK")

# 6. 多边形自交拒绝
r = manager.post(base + "/field/areas",
    data={"name": "自交多边形", "habitat": "x", "type": "polygon",
          "vertices": "40.001,116.338\n40.003,116.340\n40.003,116.338\n40.001,116.340\n40.001,116.338",
          "centerLat": "40.002", "centerLng": "116.339"},
    allow_redirects=True)
assert ("自交" in r.text or "面积太小" in r.text), r.text[:300]
print("polygon self-intersect rejected: OK")

# 7. 找回密码（回答问题形式）
r = requests.Session(); r.trust_env = False
r.post(base + "/register", data={"username": "lostpass01", "displayName": "测试同学",
    "password": "Abcd1234", "question": "你的家乡是哪座城市？", "answer": "杭州"}, allow_redirects=True)
s2 = requests.Session(); s2.trust_env = False
r = s2.post(base + "/forgot-password",
    data={"username": "lostpass01", "answer": "杭州", "password": "NewPass123"}, allow_redirects=True)
assert r.status_code == 200 and "密码已重置" in r.text
r = s2.post(base + "/login", data={"username": "lostpass01", "password": "NewPass123"}, allow_redirects=True)
assert r.status_code == 200 and "欢迎回来" in r.text
print("forgot-password (security question): OK")

# 8. 物种详情：分类路径 + 经审核观察 + 知识关系入口
r = requests.get(base + "/species/ginkgo", timeout=30)
assert r.status_code == 200 and "分类路径" in r.text and "植物界" in r.text and "银杏门" in r.text
assert "经审核的观察记录" in r.text and "专家已确认" in r.text
assert "知识关系" in r.text
print("species detail (taxon path + reviewed obs + knowledge): OK")

print("ALL TASKBOOK GAP TESTS PASSED")
