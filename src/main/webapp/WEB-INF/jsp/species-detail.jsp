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
      <h2>物种样本（${samples.size()}）</h2>
      <c:if test="${empty samples}"><p class="empty">还没有人为这个物种上传样本。</p></c:if>
      <c:forEach var="s" items="${samples}">
        <div class="cand">
          <span><strong>${s.media_type == 'IMAGE' ? '图像' : '音频'}</strong>
            <small class="meta">${s.source_type} · ${s.created}</small></span>
          <c:if test="${s.has_file}">
            <a href="${ctx}/api/samples/${s.id}/file" target="_blank">查看 / 播放</a>
          </c:if>
        </div>
      </c:forEach>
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
            <label>文件<input type="file" name="file" required></label>
            <button type="submit">上传样本</button>
          </form>
        </c:otherwise>
      </c:choose>
    </section>
  </div>
<%@ include file="common/footer.jspf" %>
