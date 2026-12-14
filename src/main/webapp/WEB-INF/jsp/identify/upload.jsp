<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>识图与知音 · 森知</title>
  <link rel="stylesheet" href="<c:url value='/identify.css'/>">
  <script src="<c:url value='/identify-upload.js'/>" defer></script>
</head>
<body>
<main class="identify-upload-page">
  <c:set var="activeIdentifyPage" value="upload"/>
  <%@ include file="nav.jspf" %>
  <header class="page-heading">
    <h1>识图与知音</h1>
    <p class="page-meta">选择本地文件，或使用样例进行辨识。</p>
  </header>
  <%-- 游客提交到试用接口，登录后提交会创建辨识任务。 --%>
  <c:set var="visitor" value="${empty actor}"/>
  <c:set var="imageAction" value="${visitor ? '/identify/try' : '/identify/tasks'}"/>
  <c:if test="${not empty trial}">
    <section id="trial-result">
      <h2>识别结果</h2>
      <p><c:out value="${trial.model}"/></p>
      <c:if test="${trial.uncertain}">
        <p class="notice">这张照片的候选结果不够确定，可以换一张细节更清楚的照片。</p>
      </c:if>
      <c:if test="${empty trial.candidates}"><p>暂无可显示的候选。</p></c:if>
      <ol class="trial-candidates">
        <c:forEach var="candidate" items="${trial.candidates}">
          <li>
            <a href="<c:url value='/species/${candidate.id}'/>">
              <img src="<c:out value='${candidate.photo}'/>" alt="">
              <c:out value="${candidate.cn}"/>
            </a>
            <small><c:out value="${candidate.latin}"/></small>
            <fmt:formatNumber value="${candidate.similarity}" minFractionDigits="3" maxFractionDigits="3"/>
          </li>
        </c:forEach>
      </ol>
    </section>
  </c:if>
  <div class="upload-forms">
    <section class="upload-card">
      <h2>${visitor ? '游客试用' : '识图'}</h2>
      <c:if test="${visitor}">
        <p>游客可以试用图片识别。登录后可使用全部任务类型并保存观察。</p>
        <div class="actions"><a href="<c:url value='/'/>">返回观察台登录</a></div>
      </c:if>
      <form method="post" enctype="multipart/form-data" action="<c:url value='${imageAction}'/>">
        <label class="file-picker">图片文件
          <span class="upload-hint">JPG 或 PNG，最多 10 MB</span>
          <input type="file" name="file" accept="image/jpeg,image/png">
        </label>
        <figure class="upload-preview" data-upload-preview hidden>
          <figcaption role="status"></figcaption>
          <img alt="所选图片预览">
          <p class="preview-message" role="status" hidden></p>
        </figure>
        <div class="upload-options">
          <c:if test="${not visitor}">
            <label>任务类型
              <select name="taskType">
                <option value="ANIMAL" ${imageType == 'ANIMAL' ? 'selected' : ''}>动物识别</option>
                <option value="PLANT" ${imageType == 'PLANT' ? 'selected' : ''}>植物识别</option>
                <option value="INDIVIDUAL">动物个体比对</option>
                <option value="COUNT">无人机影像计数</option>
              </select>
            </label>
          </c:if>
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
        </div>
        <c:if test="${not visitor}">
          <fieldset class="optional-fields">
            <legend>观察信息（选填）</legend>
            <label>观察说明<textarea name="note" rows="2" maxlength="1200"></textarea></label>
            <p id="coordinate-help" class="upload-hint">填写经纬度时请同时填写两项，用于地理分布统计。</p>
            <div class="upload-options">
              <label>纬度<input name="lat" type="number" step="any" min="-90" max="90" placeholder="如 40.0014" aria-describedby="coordinate-help"></label>
              <label>经度<input name="lng" type="number" step="any" min="-180" max="180" placeholder="如 116.3384" aria-describedby="coordinate-help"></label>
            </div>
          </fieldset>
        </c:if>
        <button type="submit">${visitor ? '试用识别（不保存）' : '上传图片'}</button>
      </form>
    </section>
    <c:if test="${not visitor}">
      <section id="sound" class="upload-card">
        <h2>知音</h2>
        <%-- 录音表单固定提交 SOUND，识图表单的类型由下拉框决定。 --%>
        <form method="post" enctype="multipart/form-data" action="<c:url value='/identify/tasks'/>">
          <input type="hidden" name="taskType" value="SOUND">
          <label class="file-picker">录音文件
            <span class="upload-hint">WAV、MP3 或 WebM，最多 10 MB</span>
            <input type="file" name="file" accept=".wav,.mp3,.webm,audio/wav,audio/mpeg,audio/webm">
          </label>
          <figure class="upload-preview" data-upload-preview hidden>
            <figcaption role="status"></figcaption>
            <audio controls preload="metadata" aria-label="所选录音预览"></audio>
            <p class="preview-message" role="status" hidden></p>
          </figure>
          <label>声音样例
            <select name="sample">
              <option value="">使用上传文件</option>
              <option value="bird-1">演示录音一</option>
              <option value="bird-2">演示录音二</option>
              <option value="bird-3">演示录音三</option>
            </select>
          </label>
          <fieldset class="optional-fields">
            <legend>观察信息（选填）</legend>
            <label>观察说明<textarea name="note" rows="2" maxlength="1200"></textarea></label>
          </fieldset>
          <button type="submit">上传录音</button>
        </form>
      </section>
    </c:if>
  </div>
</main>
</body>
</html>
