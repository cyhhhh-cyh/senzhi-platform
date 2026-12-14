# -*- coding: utf-8 -*-
"""社区/问答/举报/草稿/转专家 全流程回归（针对社区页面简化改版）。"""
from pathlib import Path
import requests, re, sys

base = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:18762"
PWD = "SenZhi2026!"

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

observer = login("observer")
admin = login("admin")
expert = login("expert")
other = login("ranger2")

# 1. 发帖（草稿 → 编辑 → 提交审核）
r = observer.get(base + "/community/posts/new")
assert r.status_code == 200 and "存为草稿" in r.text
r = observer.post(base + "/community/posts",
    data={"category": "NOTE", "title": "", "body": "改版后草稿测试", "draft": "true"}, allow_redirects=True)
assert r.status_code == 200, r.text[:200]
m = re.search(r"/community/posts/([0-9a-f-]{36})", r.url)
assert m, r.url
post_id = m.group(1)
assert "草稿仅自己可见" in r.text
print("draft save: OK")

r = observer.get(base + "/community/mine")
assert post_id in r.text and "草稿" in r.text
print("draft in mine: OK")

r = observer.post(base + "/community/posts",
    data={"id": post_id, "category": "NOTE", "title": "改版测试帖", "body": "草稿提交审核。"},
    allow_redirects=True)
assert r.status_code == 200 and "待审核" in r.text
print("draft edit -> pending: OK")
assert post_id not in get(other, "/community?q=改版测试帖").text

# 2. 管理员审核通过
r = admin.post(base + f"/community/moderation/posts/{post_id}", data={"action": "APPROVED"}, allow_redirects=True)
assert r.status_code == 200
r = other.get(base + f"/community/posts/{post_id}")
assert r.status_code == 200 and "改版测试帖" in r.text
print("approve -> public: OK")

# 公开列表可以按标题、正文搜索，切换分类时仍按关键词筛选。
get(other, "/community?q=改版测试帖", post_id)
get(other, "/community?category=NOTE&q=草稿提交审核", post_id)
assert post_id not in get(other, "/community?category=SCIENCE&q=草稿提交审核").text
assert post_id not in get(other, "/community?category=NOTE&q=无关关键词").text
print("published post search + category: OK")

# 3. 评论 + 管理员隐藏评论
r = observer.post(base + f"/community/posts/{post_id}/comments", data={"body": "改版评论测试"}, allow_redirects=True)
assert r.status_code == 200 and "改版评论测试" in r.text
r = admin.get(base + "/community/moderation")
m = re.search(r"/community/moderation/comments/(\d+)/hide", r.text)
assert m, "no hide form on moderation page"
admin.post(base + f"/community/moderation/comments/{m.group(1)}/hide", allow_redirects=True)
r = observer.get(base + f"/community/posts/{post_id}")
assert "改版评论测试" not in r.text
print("comment + hide: OK")

# 4. 举报 + 处理（处理意见选填，新改动：note 不填也能处理）
r = other.post(base + f"/community/posts/{post_id}/report", data={"reason": "测试举报原因"}, allow_redirects=True)
assert r.status_code == 200 and "举报已提交" in r.text
r = admin.get(base + "/community/moderation")
m = re.search(r"/community/moderation/reports/(\d+)", r.text)
assert m, "no report form"
report_id = m.group(1)
r = admin.post(base + f"/community/moderation/reports/{report_id}", data={"action": "KEEP", "note": ""}, allow_redirects=True)
assert r.status_code == 200 and "举报已处理" in r.text
print("report + handle (optional note): OK")

# 5. 专家问答：提问 → 分派 → 答复 → 关闭
r = observer.post(base + "/community/questions",
    data={"title": "改版提问测试", "body": "喜鹊和灰喜鹊怎么区分？"}, allow_redirects=True)
assert r.status_code == 200
m = re.search(r"/community/questions/([0-9a-f-]{36})", r.url)
assert m, r.url
qid = m.group(1)
r = admin.get(base + f"/community/questions/{qid}")
opts = re.findall(r'<option value="([^"]+)"', r.text)
expert_id = next((v for v in opts if v), None)
assert expert_id, "expert options not found"
admin.post(base + f"/community/questions/{qid}/assign", data={"expertId": expert_id}, allow_redirects=True)
r = expert.post(base + f"/community/questions/{qid}/accept", allow_redirects=True)
assert r.status_code == 200 and "处理中" in r.text, "accept step"
r = expert.post(base + f"/community/questions/{qid}/reply",
    data={"body": "喜鹊尾长体大黑白分明，灰喜鹊整体灰蓝。"}, allow_redirects=True)
assert r.status_code == 200 and "喜鹊尾长" in r.text
print("question assign/accept/reply: OK")
r = observer.post(base + f"/community/questions/{qid}/close", data={"publicFlag": "true"}, allow_redirects=True)
assert r.status_code == 200 and "已关闭" in r.text
print("question assign/reply/close: OK")

# 6. 通知页 + 全部已读
r = get(observer, "/community/notices", "站内通知")
r = observer.post(base + "/community/notices/read-all", allow_redirects=True)
assert r.status_code == 200
print("notices + read-all: OK")

# 7. 智能问答转专家 API + 新状态机（待分配→分派→待接收→接受→答复→关闭）
r = observer.post(base + "/api/chat", json={"question": "如何提交有效的野外观察记录？"})
assert r.status_code == 200
qa = r.json()
r = observer.post(base + "/api/chat/to-expert", json={"question": "如何提交有效的野外观察记录？", "answer": qa.get("answer", "")})
assert r.status_code == 200, r.text[:200]
te = r.json()["id"]
r = observer.get(base + "/api/questions/" + te)
assert r.status_code == 200 and r.json()["state_code"] == "OPEN"
a = login("admin")
a.post(base + "/api/questions/" + te + "/assign", json={"expertId": "expert"})
r = expert.post(base + "/api/questions/" + te + "/accept")
assert r.status_code == 200
r = expert.post(base + "/api/questions/" + te + "/reply", json={"body": "先上传照片再填写说明即可。"})
assert r.status_code == 200
print("qa-to-expert + new state machine: OK")

# 8. 管理员概览（含新地图/图表）
r = get(admin, "/admin", "走查地图")
print("admin dashboard with map/charts: OK")

# 9. 修改稿通过前，游客看原文和原图，作者和管理员看修改稿。
static = Path(__file__).resolve().parents[1] / "src/main/resources/static"
photo = ("leaf.jpg", (static / "photos/ginkgo.jpg").read_bytes(), "image/jpeg")
audio = ("bird.wav", (static / "audio/bird-1.wav").read_bytes(), "audio/wav")
visitor = S()
post = f"/community/posts/{post_id}"
review = base + f"/community/moderation/posts/{post_id}"
edit = {"id": post_id, "category": "NOTE", "title": "修订版", "body": "修订后的记录"}
r = observer.post(base + "/community/posts", data=edit, files={"file": photo})
assert r.status_code == 200 and "修改稿" in r.text
get(visitor, post, "草稿提交审核。")
get(admin, post, "修订后的记录")
get(admin, post + "?published=true", "草稿提交审核。")
image = base + f"/api/posts/{post_id}/image"
assert visitor.get(image).status_code == 404
assert admin.get(image).status_code == 200
assert admin.get(image + "?published=true").status_code == 404
assert admin.post(review, data={"action": "REJECTED", "note": "需要补充日期"}).ok
get(observer, post, "需要补充日期")
get(visitor, post, "草稿提交审核。")
edit["body"] = "12月14日的记录"
assert observer.post(base + "/community/posts", data=edit).ok
assert admin.post(review, data={"action": "APPROVED"}).ok
assert visitor.get(image).status_code == 200
assert "需要补充日期" not in get(visitor, post, edit["body"]).text
get(observer, post, "需要补充日期")
reports = get(admin, "/api/admin/reports").json()
assert any(str(item["id"]) == report_id and item["handle_note"] == "保留帖子" for item in reports)
assert other.post(base + post + "/report", data={"reason": "下架测试"}).ok
reports = get(admin, "/api/admin/reports").json()
pending = next(r for r in reports if r["post_id"] == post_id and r["state_code"] == "PENDING")
handle = base + "/community/moderation/reports/" + str(pending["id"])
assert admin.post(handle, data={"action": "REMOVE"}).ok
assert visitor.get(base + post).status_code == 403
get(observer, post, "下架帖子")
print("revision + review history + default report notes: OK")

# 10. 意向专家尚未分派时不能看附件。拒收后回列表，重新分派后可补充图片。
get(observer, "/community/questions/new", "意向专家")
question = {"title": "这是什么鸟？", "body": "听录音", "preferredExpertId": "expert",
            "direction": "鸟类"}
invalid = ("bad.wav", b"invalid", "audio/wav")
assert observer.post(base + "/community/questions", data=question, files={"file": invalid}).status_code == 400
r = observer.post(base + "/community/questions", data=question, files={"file": audio})
assert r.ok and "<audio" in r.text
path = r.url.removeprefix(base)
url = base + path
get(admin, path, "提问人意向")
assert expert.get(url + "/attachment").status_code == 403
assert admin.post(url + "/assign", data={"expertId": "expert"}).ok
assert expert.get(url + "/attachment").content == audio[1]
r = expert.post(url + "/reject", data={"note": "请转交其他专家"})
assert r.ok and r.url == base + "/community/questions" and "已拒收" in r.text
assert expert.get(url + "/attachment").status_code == 403
expert2 = login("expert2")
assert admin.post(url + "/assign", data={"expertId": "expert2"}).ok
assert expert2.post(url + "/accept").ok
assert expert2.post(url + "/more", data={"body": "请补充现场照片"}).ok
assert observer.post(url + "/supplement", data={"body": ""}).status_code == 400
r = observer.post(url + "/supplement", files={"file": photo})
assert r.ok and "处理中" in r.text
material = re.search(r'src="([^"]+/replies/\d+/attachment)"', r.text).group(1)
assert get(expert2, material).headers["Content-Type"].startswith("image/jpeg")
assert other.get(base + material).status_code == 403
assert expert2.post(url + "/reply", data={"body": "白头鹎"}).ok
assert observer.post(url + "/close", data={"publicFlag": "true"}).ok
get(visitor, material)
print("expert preference + audio + reject + photo supplement: OK")

print("ALL COMMUNITY REGRESSION TESTS PASSED")
