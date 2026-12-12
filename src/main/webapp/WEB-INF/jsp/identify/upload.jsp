<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>识图与知音 · 森知</title>
  <link rel="stylesheet" href="<c:url value='/identify.css'/>">
</head>
<body>
<main>
  <%@ include file="nav.jspf" %>
  <h1>识图与知音</h1>
  <c:choose>
    <c:when test="${empty actor}">
      <section>
        <p>请先登录，登录后再打开这个页面上传文件。</p>
        <a href="<c:url value='/'/>#home">返回观察台登录</a>
      </section>
    </c:when>
    <c:otherwise>
      <div class="upload-forms">
        <section>
          <h2>识图</h2>
          <form method="post" enctype="multipart/form-data" action="<c:url value='/identify/tasks'/>">
            <label>任务类型
              <select name="taskType">
                <option value="ANIMAL" ${imageType == 'ANIMAL' ? 'selected' : ''}>动物识别</option>
                <option value="PLANT" ${imageType == 'PLANT' ? 'selected' : ''}>植物识别</option>
                <option value="INDIVIDUAL">动物个体比对</option>
                <option value="COUNT">无人机影像计数</option>
              </select>
            </label>
            <p>上传一张 JPG 或 PNG（最多 10 MB），也可以选一张演示样图。</p>
            <label>图片文件<input type="file" name="file" accept="image/jpeg,image/png"></label>
            <label>图片样例
              <select name="sample">
                <option value="">使用上传文件</option>
                <c:forEach var="image" items="${imageSamples}">
                  <option value="<c:out value='${image.id}'/>" ${selectedSample == image.id ? 'selected' : ''}>
                    <c:out value="${image.cn}"/>
                  </option>
                </c:forEach>
                <option value="seed-closeup" ${selectedSample == 'seed-closeup' ? 'selected' : ''}>种子特写</option>
              </select>
            </label>
            <label>观察说明（选填）<textarea name="note" rows="2" maxlength="1200"></textarea></label>
            <button type="submit">上传图片</button>
          </form>
        </section>
        <section id="sound">
          <h2>知音</h2>
          <form method="post" enctype="multipart/form-data" action="<c:url value='/identify/tasks'/>">
            <input type="hidden" name="taskType" value="SOUND">
            <p>上传一段 WAV、MP3 或 WebM（最多 10 MB），也可以选一段演示录音。</p>
            <label>录音文件<input type="file" name="file" accept=".wav,.mp3,.webm,audio/wav,audio/mpeg,audio/webm"></label>
            <label>声音样例
              <select name="sample">
                <option value="">使用上传文件</option>
                <option value="bird-1">演示录音一</option>
                <option value="bird-2">演示录音二</option>
                <option value="bird-3">演示录音三</option>
              </select>
            </label>
            <label>观察说明（选填）<textarea name="note" rows="2" maxlength="1200"></textarea></label>
            <button type="submit">上传录音</button>
          </form>
        </section>
      </div>
    </c:otherwise>
  </c:choose>
</main>
</body>
</html>
