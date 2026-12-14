<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="首页"/>
<c:set var="section" value="home"/>
<%@ include file="common/header.jspf" %>
  <header class="home-hero">
    <div>
      <h1>野生动植物识别与知识服务平台</h1>
      <p>上传照片让本地模型给出候选，向鉴定专家请教，跟队友一起完成校园走查。</p>
      <div class="actions">
        <a class="button" href="${ctx}/identify/upload">识图</a>
        <a class="button secondary" href="${ctx}/identify/upload#sound">知音</a>
        <a class="button secondary" href="${ctx}/species">图鉴知识</a>
        <a class="button secondary" href="${ctx}/qa">知道问答</a>
        <c:if test="${empty actor}"><a class="button secondary" href="${ctx}/login">登录体验</a></c:if>
      </div>
    </div>
    <a href="${ctx}/species/kingfisher"><img src="${ctx}/photos/kingfisher.jpg" alt="查看普通翠鸟图鉴"></a>
  </header>
  <dl class="metrics">
    <div><dt>物种档案</dt><dd>${stats['物种档案']} <small>种</small></dd></div>
    <div><dt>观察记录</dt><dd>${stats['观察记录']} <small>条</small></dd></div>
    <div><dt>公开分享</dt><dd>${stats['公开分享']} <small>篇</small></dd></div>
    <div><dt>调查任务</dt><dd>${stats['调查任务']} <small>个</small></dd></div>
  </dl>

  <section class="card">
    <h2>游客试用识别</h2>
    <p class="meta">不上传照片只计算候选，不写入任何数据。</p>
    <form class="form" method="post" action="${ctx}/try" enctype="multipart/form-data">
      <label>选择照片<input type="file" name="file" accept="image/jpeg,image/png" required></label>
      <button type="submit">试用识别</button>
    </form>
    <c:if test="${not empty trial}">
      <h3>识别结果（${trial.model}）</h3>
      <c:if test="${trial.uncertain}"><p class="notice">模型对这张照片不太确定，可能超出图鉴范围。登录后可保存观察并请专家复核。</p></c:if>
      <c:forEach var="c" items="${trial.candidates}">
        <div class="cand">
          <img src="${c.photo}" alt="${c.cn}">
          <span><strong><a href="${ctx}/species/${c.id}">${c.cn}</a></strong> <small class="meta">${c.latin}</small></span>
          <span class="score">${c.similarity}</span>
        </div>
      </c:forEach>
    </c:if>
  </section>

  <section class="card">
    <h2>演示物种</h2>
    <div class="grid">
      <c:forEach var="s" items="${species}">
        <a class="species-card" href="${ctx}/species/${s.id}">
          <img src="${s.photo}" alt="${s.cn}">
          <div class="cap"><strong>${s.cn}</strong><small>${s.latin}</small></div>
        </a>
      </c:forEach>
    </div>
    <p class="meta" style="margin-top:12px"><a href="${ctx}/species">查看全部图鉴</a></p>
  </section>

  <section class="card">
    <h2>科普内容</h2>
    <c:forEach var="p" items="${recentPosts}">
      <div class="cand">
        <span>
          <strong><a href="${ctx}/community/posts/${p.id}">${p.title}</a></strong>
          <small class="meta">${p.author} · ${p.created}</small>
        </span>
      </div>
    </c:forEach>
    <p class="meta" style="margin-top:10px">
      <a href="${ctx}/community">社区动态</a> ·
      <a href="${ctx}/community/questions">专家问答</a>
    </p>
  </section>

  <section class="card">
    <h2>平台怎么做？</h2>
    <ol>
      <li><b>识图与知音</b>：上传照片由本地 CLIP 模型给出三个候选；声音辨识为教学模拟并已标注。</li>
      <li><b>专家复核</b>：对候选不确定的观察，可以申请鉴定专家确认或补充材料。</li>
      <li><b>校园走查</b>：带队人发布任务，队员到点拍照上报坐标，导出 CSV 验收。</li>
      <li><b>社区与知道</b>：分享观察笔记；智能问答答不上来可一键转专家。</li>
    </ol>
  </section>
<%@ include file="common/footer.jspf" %>
