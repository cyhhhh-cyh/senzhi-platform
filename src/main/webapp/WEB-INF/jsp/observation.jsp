<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="观察详情"/>
<c:set var="section" value="records"/>
<%@ include file="common/header.jspf" %>
  <div class="detail-hero">
    <c:choose>
      <c:when test="${obs.sound_task_id != null}">
        <section class="card" style="margin:0">
          <h3>声音辨识记录</h3>
          <audio controls src="${ctx}/api/sound/observations/${obs.id}/audio"></audio>
        </section>
      </c:when>
      <c:otherwise>
        <img class="hero-img" src="${ctx}/api/observations/${obs.id}/photo" alt="观察照片">
      </c:otherwise>
    </c:choose>
    <div>
      <h1>${empty obs.conclusion_name ? '待鉴定观察' : obs.conclusion_name}</h1>
      <p class="meta">${obs.owner_name} · ${obs.created} ·
        <span class="status ${obs.state_code == 'PENDING' ? 'warn' : ''}">${obs.state_code}</span></p>
      <p>${obs.note}</p>
      <p class="meta">识别模型：${obs.model_name}${obs.uncertain ? '（模型不确定）' : ''}</p>
      <c:if test="${obs.original_available}">
        <p><a href="${ctx}/api/observations/${obs.id}/original">下载原图</a></p>
      </c:if>
    </div>
  </div>

  <div class="two-cols">
    <div>
      <section class="card">
        <h2>候选物种</h2>
        <c:forEach var="c" items="${candidates}">
          <div class="cand">
            <img src="${c.photo}" alt="">
            <span><strong>${c.rank_no}. <a href="${ctx}/species/${c.id}">${c.cn}</a></strong>
              <small class="meta">${c.latin}</small></span>
            <span class="score">${c.similarity}</span>
          </div>
        </c:forEach>
        <c:if test="${empty candidates}"><p class="empty">无候选记录。</p></c:if>
      </section>
      <section class="card">
        <h2>复核过程</h2>
        <ol class="timeline">
          <c:forEach var="e" items="${events}">
            <li>
              <p class="meta"><b>${e.actor_name}</b> · ${e.event_type} · ${e.created}</p>
              <p>${e.body}</p>
              <c:if test="${e.has_photo}">
                <img class="img-frame" style="max-width:220px" src="${ctx}/api/observations/${obs.id}/photo?event=${e.id}" alt="补充照片">
              </c:if>
            </li>
          </c:forEach>
        </ol>
      </section>
    </div>
    <div>
      <c:if test="${mine and obs.state_code == 'SAVED'}">
        <section class="card">
          <h3>申请专家复核</h3>
          <form class="form" method="post" action="${ctx}/observations/${obs.id}/request">
            <label>想请专家看什么<textarea name="note" required maxlength="1000"></textarea></label>
            <button type="submit">提交复核申请</button>
          </form>
        </section>
      </c:if>
      <c:if test="${mine and obs.state_code == 'MORE'}">
        <section class="card">
          <h3>补充材料</h3>
          <form class="form" method="post" action="${ctx}/observations/${obs.id}/supplement" enctype="multipart/form-data">
            <label>补充说明<textarea name="note" required maxlength="1000"></textarea></label>
            <label>现场照片（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label>
            <button type="submit">提交补充</button>
          </form>
        </section>
      </c:if>
      <c:if test="${assignedExpert and (obs.state_code == 'PENDING' or obs.state_code == 'MORE')}">
        <section class="card">
          <h3>专家复核</h3>
          <form class="form" method="post" action="${ctx}/observations/${obs.id}/reply">
            <label>结论
              <select name="action">
                <option value="CONFIRMED">确认鉴定（并选物种）</option>
                <option value="MORE">需要补充材料</option>
                <option value="UNSURE">暂无法确定</option>
              </select>
            </label>
            <label>确认物种
              <select name="species">
                <option value="">保持候选不变</option>
                <c:forEach var="s" items="${speciesList}">
                  <option value="${s.id}">${s.cn}</option>
                </c:forEach>
              </select>
            </label>
            <label>鉴定依据<textarea name="note" required maxlength="1000"></textarea></label>
            <button type="submit">提交复核意见</button>
          </form>
        </section>
      </c:if>
    </div>
  </div>
<%@ include file="common/footer.jspf" %>
