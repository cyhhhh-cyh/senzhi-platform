<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${sp.cn}"/>
<c:set var="section" value="species"/>
<%@ include file="common/header.jspf" %>
  <div class="detail-hero">
    <img class="hero-img" src="${sp.photo}" alt="${sp.cn}">
    <div>
      <h1>${sp.cn}</h1>
      <p class="meta">${sp.latin} · ${sp.en}</p>
      <p>
        <span class="status">${sp.kind}</span> <span class="status">${sp.family}</span>
      </p>
      <p class="meta">分类路径：
        <c:forEach var="node" items="${taxonPath}" varStatus="st">
          <a href="${ctx}/species?taxon=${node.id}">${node.name}</a>
          <c:if test="${not st.last}"> &gt; </c:if>
        </c:forEach>
      </p>
      <h3>识别要点</h3>
      <p>${sp.clue}</p>
      <h3>生境</h3>
      <p>${sp.habitat}</p>
      <p class="meta">出处：${sp.source}</p>
      <p class="meta">照片：${sp.credit}（${sp.license}）</p>
      <p class="actions">
        <a class="button" href="${ctx}/identify/upload?sample=${sp.id}">用这张样片识图</a>
        <a class="button secondary" href="${ctx}/knowledge?speciesId=${sp.id}">知识关系</a>
        <a class="button secondary" href="${ctx}/qa">向智能问答提问</a>
        <a class="button secondary" href="${ctx}/community/questions/new">向专家求证</a>
        <c:choose>
          <c:when test="${empty actor}">
            <a class="button secondary" href="${ctx}/login">登录后收藏</a>
          </c:when>
          <c:otherwise>
            <form class="inline" method="post" action="${ctx}/species/${sp.id}/favorite">
              <button class="secondary" type="submit">${favorited ? '取消收藏' : '收藏'}</button>
            </form>
            <a class="button secondary" href="${ctx}/favorites">我的收藏</a>
          </c:otherwise>
        </c:choose>
      </p>
    </div>
  </div>

  <c:if test="${not empty reviewedObservations}">
    <section class="card">
      <h2>经审核的观察记录</h2>
      <c:forEach var="o" items="${reviewedObservations}">
        <div class="cand">
          <span>
            <strong><a href="${ctx}/observations/${o.id}">${o.owner_name} 的观察</a></strong>
            <small class="meta">${o.done_date} · ${o.note}</small>
          </span>
          <span class="status ok">专家已确认</span>
        </div>
      </c:forEach>
    </section>
  </c:if>

  <c:if test="${actor.role == 'EXPERT'}">
    <section class="card">
      <h2>提交条目修改建议（经管理员审核后更新）</h2>
      <form class="form" method="post" action="${ctx}/species/${sp.id}/suggest">
        <label>修改字段
          <select name="fieldName">
            <option value="clue">识别要点</option>
            <option value="habitat">生境</option>
            <option value="source">资料来源</option>
          </select>
        </label>
        <label>建议内容<textarea name="newText" required maxlength="600"></textarea></label>
        <button class="secondary" type="submit">提交建议</button>
      </form>
    </section>
  </c:if>

  <div class="two-cols">
    <section class="card">
      <h2>物种样本（${sampleTotal}）</h2>
      <p class="meta">图像 ${imgCount} · 音频 ${audCount} · 用户上传样本，仅供学习参考，未经专家鉴定。</p>
      <form class="form" method="get" action="${ctx}/species/${sp.id}">
        <div class="actions">
          <label style="margin:0">类型
            <select name="sampleMedia">
              <option value="">全部</option>
              <option value="IMAGE" ${sampleMedia == 'IMAGE' ? 'selected' : ''}>图像（${imgCount}）</option>
              <option value="AUDIO" ${sampleMedia == 'AUDIO' ? 'selected' : ''}>音频（${audCount}）</option>
            </select>
          </label>
          <label style="margin:0">来源
            <select name="sampleSource">
              <option value="">全部</option>
              <option value="识别" ${sampleSource == '识别' ? 'selected' : ''}>识别</option>
              <option value="观察" ${sampleSource == '观察' ? 'selected' : ''}>观察</option>
              <option value="录入" ${sampleSource == '录入' ? 'selected' : ''}>录入</option>
            </select>
          </label>
          <button type="submit">筛选样本</button>
          <c:if test="${not empty sampleMedia or not empty sampleSource}"><a class="textlink" href="${ctx}/species/${sp.id}">清空筛选</a></c:if>
        </div>
      </form>
      <c:if test="${empty samples}"><p class="empty">${empty sampleMedia and empty sampleSource ? '还没有人为这个物种上传样本。' : '当前筛选条件下没有样本。'}</p></c:if>
      <c:forEach var="s" items="${samples}">
        <div class="cand sample-item">
          <c:choose>
            <c:when test="${s.has_file and s.media_type == 'IMAGE'}">
              <a href="${ctx}/api/samples/${s.id}/file" target="_blank" rel="noopener">
                <img class="sample-thumb" src="${ctx}/api/samples/${s.id}/file" alt="${s.source_type}·图像样本" loading="lazy">
              </a>
            </c:when>
            <c:when test="${s.has_file and s.media_type == 'AUDIO'}">
              <audio controls preload="none" src="${ctx}/api/samples/${s.id}/file"></audio>
            </c:when>
            <c:otherwise><span class="status">无文件</span></c:otherwise>
          </c:choose>
          <span class="names">
            <strong>${s.media_type == 'IMAGE' ? '图像' : '音频'} · ${s.source_type}</strong>
            <small class="meta">上传者：${empty s.uploader_name ? s.uploader_id : s.uploader_name}<c:if test="${not empty roleName[s.uploader_role]}">（${roleName[s.uploader_role]}）</c:if> · ${s.created}</small>
            <c:if test="${not empty s.file_name}"><small class="meta">${s.file_name}</small></c:if>
          </span>
          <c:if test="${s.has_file}"><a class="textlink" href="${ctx}/api/samples/${s.id}/file" target="_blank" rel="noopener">查看原文件</a></c:if>
        </div>
      </c:forEach>
      <p class="pager">
        <c:if test="${sampleOffset > 0}"><a href="${ctx}/species/${sp.id}?sampleMedia=${sampleMedia}&sampleSource=${sampleSource}&sampleOffset=${sampleOffset - 12}">上一页</a></c:if>
        <c:if test="${sampleHasMore}"><a href="${ctx}/species/${sp.id}?sampleMedia=${sampleMedia}&sampleSource=${sampleSource}&sampleOffset=${sampleOffset + 12}">下一页</a></c:if>
      </p>
    </section>
    <section class="card">
      <h2>上传样本</h2>
      <c:choose>
        <c:when test="${empty actor}"><p class="meta">登录后可为本物种上传图像或音频样本。</p></c:when>
        <c:otherwise>
          <form class="form" method="post" action="${ctx}/species/${sp.id}/sample" enctype="multipart/form-data">
            <label>介质
              <select name="media">
                <option value="IMAGE">图像（JPG/PNG）</option>
                <option value="AUDIO">音频（WAV/MP3）</option>
              </select>
            </label>
            <label>来源
              <select name="source"><option>识别</option><option>观察</option><option selected>录入</option></select>
            </label>
            <label>文件<input type="file" name="file" required accept="image/jpeg,image/png,audio/wav,audio/mpeg,audio/webm"></label>
            <small class="meta">支持 JPG/PNG 图片或 WAV/MP3/WebM 音频，单个文件不超过 10 MB。</small>
            <button type="submit">上传样本</button>
          </form>
        </c:otherwise>
      </c:choose>
    </section>
  </div>
<%@ include file="common/footer.jspf" %>
