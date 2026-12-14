<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="系统概览"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>管理员概览</h1>
  <p class="meta">统计时间：${data.statTime} ·
    <a href="${ctx}/admin/accounts">账号管理</a> ·
    <a href="${ctx}/admin/samples">样本管理</a> ·
    <a href="${ctx}/admin/species">物种档案</a> ·
    <a href="${ctx}/admin/db">数据库浏览</a> ·
    <a href="${ctx}/admin/logs">操作日志</a> ·
    <a href="${ctx}/community/moderation">内容审核</a>
  </p>

  <form class="form card filter-panel" method="get" action="${ctx}/admin">
    <p class="actions">
      <label style="margin:0">物种类别
        <select name="kind">
          <option value="">全部</option>
          <option value="动物" ${kind == '动物' ? 'selected' : ''}>动物</option>
          <option value="植物" ${kind == '植物' ? 'selected' : ''}>植物</option>
        </select>
      </label>
      <label style="margin:0">单位
        <select name="org">
          <option value="">全部</option>
          <c:forEach var="o" items="${orgs}">
            <option value="${o.org_code}" ${org == o.org_code ? 'selected' : ''}>${o.org_code}</option>
          </c:forEach>
        </select>
      </label>
      <label style="margin:0">作业区
        <select name="area">
          <option value="">全部</option>
          <c:forEach var="a" items="${areaList}">
            <option value="${a.id}" ${area == a.id ? 'selected' : ''}>${a.name}</option>
          </c:forEach>
        </select>
      </label>
      <label style="margin:0">日期范围
        <select name="days">
          <option value="7" ${days == 7 ? 'selected' : ''}>近 7 天</option>
          <option value="30" ${days == 30 ? 'selected' : ''}>近 30 天</option>
          <option value="365" ${days == 365 ? 'selected' : ''}>近一年</option>
        </select>
      </label>
      <button type="submit">筛选</button>
      <c:if test="${not empty kind or not empty org or not empty area or days != 30}">
        <a href="${ctx}/admin">清除筛选</a>
      </c:if>
    </p>
  </form>

  <section class="card">
    <h2>平台数据</h2>
    <dl class="metrics">
      <div><dt>物种档案</dt><dd>${data.species} <small>种</small></dd><span class="meta">动物 ${data.animals} · 植物 ${data.plants}</span></div>
      <div><dt>观察记录</dt><dd>${data.records} <small>条</small></dd><span class="meta">待复核 ${data.pending} 条</span></div>
      <div><dt>注册账号</dt><dd>${data.accounts}</dd></div>
      <div><dt>调查任务</dt><dd>${data.tasks}</dd></div>
      <div><dt>作业区</dt><dd>${data.areaCount}</dd></div>
      <div><dt>计划点</dt><dd>${data.pointCount}</dd></div>
      <div><dt>单位</dt><dd>${data.unitCount}</dd></div>
      <div><dt>公开分享</dt><dd>${data.postCount}</dd></div>
      <div><dt>专家问题</dt><dd>${data.questionCount}</dd></div>
      <div><dt>样本</dt><dd>${data.sampleCount}</dd></div>
    </dl>
    <div class="two-cols">
      <div>
        <h3>物种类别占比（环形图）</h3>
        <svg viewBox="0 0 160 160" style="width:150px;display:block;margin:6px 0">
          <c:set var="animalPct" value="${data.species == 0 ? 0 : data.animals * 100 / data.species}"/>
          <circle cx="80" cy="80" r="58" fill="none" stroke="#e6ede8" stroke-width="26"/>
          <circle cx="80" cy="80" r="58" fill="none" stroke="#305847" stroke-width="26"
                  stroke-dasharray="${animalPct * 3.645} 364.5" transform="rotate(-90 80 80)"/>
          <text x="80" y="75" text-anchor="middle" font-size="15" font-weight="bold">${data.species}</text>
          <text x="80" y="93" text-anchor="middle" font-size="11" fill="#505e54">物种总数</text>
        </svg>
        <p class="meta">动物 ${data.animals} 种 · 植物 ${data.plants} 种</p>
      </div>
      <div>
        <h3>观察状态分布（柱状图）</h3>
        <c:forEach var="s" items="${data.statuses}">
          <div class="cand">
            <span style="width:120px"><strong>${s.state_code}</strong></span>
            <span style="flex:1"><div style="background:#8fb3a2;height:10px;border-radius:3px;width:${s.qty * 8}px"></div></span>
            <span class="status">${s.qty}</span>
          </div>
        </c:forEach>
        <h3>任务状态分布</h3>
        <c:forEach var="s" items="${data.taskStatuses}">
          <span class="status">${s.state_code}：${s.qty}</span>
        </c:forEach>
      </div>
    </div>
  </section>

  <section class="card">
    <h2>近 7 天新增观察（折线图）</h2>
    <c:choose>
      <c:when test="${not empty trendPts}">
        <svg viewBox="0 0 700 210" style="width:100%;max-width:700px">
          <c:forEach var="y" begin="1" end="4">
            <line x1="46" y1="${26 + y * 40}" x2="688" y2="${26 + y * 40}" stroke="#e3e8e3" stroke-width="1"/>
          </c:forEach>
          <c:forEach var="pt" items="${trendPts}" varStatus="st">
            <c:if test="${st.index > 0}">
              <line x1="${trendPts[st.index - 1][0]}" y1="${trendPts[st.index - 1][1]}"
                    x2="${pt[0]}" y2="${pt[1]}" stroke="#305847" stroke-width="2"/>
            </c:if>
          </c:forEach>
          <c:forEach var="pt" items="${trendPts}" varStatus="st">
            <circle cx="${pt[0]}" cy="${pt[1]}" r="4" fill="#305847">
              <title>${data.trend[st.index].ds}：${data.trend[st.index].qty} 条</title>
            </circle>
            <text x="${pt[0]}" y="202" text-anchor="middle" font-size="10" fill="#505e54">${data.trend[st.index].ds}</text>
          </c:forEach>
        </svg>
      </c:when>
      <c:otherwise><p class="meta">近 7 天暂无新增。</p></c:otherwise>
    </c:choose>
  </section>

  <section class="card">
    <h2>走查地图（作业区边界 + 任务点位，点击作业区联动筛选）</h2>
    <svg viewBox="0 0 700 340" style="width:100%;max-width:700px;background:#fbfdfb;border:1px solid #d7ded7;border-radius:4px">
      <rect x="0" y="0" width="700" height="340" fill="#fbfdfb"/>
      <c:forEach var="a" items="${mapAreas}">
        <a href="${ctx}/admin?area=${a.id}" title="${a.name}（点击查看该作业区的任务与统计）">
          <polygon points="${a.polygon}" fill="#dfeee6" fill-opacity="${filterArea.id == a.id ? '0.7' : '0.35'}"
                   stroke="#305847" stroke-width="${filterArea.id == a.id ? '3' : '1.5'}"/>
        </a>
      </c:forEach>
      <c:forEach var="a" items="${mapAreas}">
        <a href="${ctx}/admin?area=${a.id}">
          <text x="${a.labelX}" y="${a.labelY}" text-anchor="middle" font-size="11" fill="#305847">${a.name}</text>
        </a>
      </c:forEach>
      <c:forEach var="p" items="${mapPoints}">
        <a href="${ctx}/field/tasks/${p.task_id}" title="${p.label}（${p.result_code}）">
          <circle cx="${p.mx}" cy="${p.my}" r="6" fill="${p.color}" stroke="#fff" stroke-width="1.5"/>
        </a>
      </c:forEach>
      <c:forEach var="p" items="${mapObsPoints}">
        <a href="${ctx}/observations/${p.id}" title="${p.species_cn} · ${p.owner_name} 的观察">
          <rect x="${p.mx - 4}" y="${p.my - 4}" width="8" height="8" fill="#3355a0" stroke="#fff" stroke-width="1"/>
        </a>
      </c:forEach>
    </svg>
    <p class="meta">
      <span class="status ok">定位通过</span>
      <span class="status">核验通过</span>
      <span class="status warn">定位例外</span>
      <span class="status" style="background:#e4e8e4">未采集</span>
      <span style="display:inline-block;width:8px;height:8px;background:#3355a0;margin:0 4px 0 12px"></span>观察记录
    </p>
  </section>

  <c:if test="${not empty filterArea}">
    <section class="card">
      <h2>作业区筛选视图：${filterArea.name}</h2>
      <p class="meta">生境：${filterArea.habitat} · 中心 (${filterArea.center_lat}, ${filterArea.center_lng}) ·
        任务 ${empty areaTasks ? 0 : areaTasks.size()} 项 · 计划点 ${areaPointCount} 个 · 采集 ${areaVisitCount} 次</p>
      <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
        <table class="list">
          <tr><th>任务</th><th>执行方式</th><th>执行人</th><th>状态</th><th>发布时间</th><th></th></tr>
          <c:forEach var="t" items="${areaTasks}">
            <tr>
              <td>${t.title}</td>
              <td>${t.task_mode == 'DRONE' ? '无人机巡查' : '地面走查'}</td>
              <td>${t.worker}</td>
              <td><span class="status">${t.state_code}</span></td>
              <td>${t.created}</td>
              <td><a href="${ctx}/field/tasks/${t.id}">进入任务</a></td>
            </tr>
          </c:forEach>
          <c:if test="${empty areaTasks}"><tr><td colspan="6">这个作业区还没有任务。</td></tr></c:if>
        </table>
      </div>
      <p class="meta"><a href="${ctx}/admin">清除筛选，返回全局概览</a></p>
    </section>
  </c:if>

  <section class="card">
    <h2>各物种样本数（点击数字进入带筛选的样本明细）</h2>
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr><th>物种</th><th>类别</th><th>图像样本</th><th>音频样本</th></tr>
        <c:forEach var="s" items="${data.speciesSamples}">
          <tr>
            <td><a href="${ctx}/species/${s.id}">${s.cn}</a></td>
            <td>${s.kind}</td>
            <td>
              <c:choose>
                <c:when test="${s.img == null or s.img == 0}">0</c:when>
                <c:otherwise><a href="${ctx}/admin/samples?species=${s.id}&media=IMAGE">${s.img}</a></c:otherwise>
              </c:choose>
            </td>
            <td>
              <c:choose>
                <c:when test="${s.aud == null or s.aud == 0}">0</c:when>
                <c:otherwise><a href="${ctx}/admin/samples?species=${s.id}&media=AUDIO">${s.aud}</a></c:otherwise>
              </c:choose>
            </td>
          </tr>
        </c:forEach>
        <tr>
          <td>待鉴定样本（未关联物种，单列）</td>
          <td>—</td>
          <td colspan="2"><a href="${ctx}/admin/samples?species=__none__">${data.samplesPending} 份</a></td>
        </tr>
      </table>
    </div>
  </section>

  <div class="two-cols">
    <section class="card">
      <h2>作业区与任务</h2>
      <c:forEach var="a" items="${data.areas}">
        <div class="cand">
          <span><strong>${a.title}</strong><small class="meta">${a.area_name} · ${a.point_count} 点 · ${a.visit_count} 次采集</small></span>
          <span class="status">${a.state_code}</span>
        </div>
      </c:forEach>
    </section>
    <section class="card">
      <h2>数据库浏览</h2>
      <p class="meta"><a href="${ctx}/admin/db">实时查看各表前 100 行</a></p>
    </section>
  </div>

  <section class="card">
    <h2>最近观察</h2>
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr><th>提交人</th><th>第一候选</th><th>状态</th><th>时间</th><th></th></tr>
        <c:forEach var="o" items="${data.recent}">
          <tr>
            <td>${o.owner_name}</td>
            <td>${o.first_name}</td>
            <td><span class="status ${o.state_code == 'PENDING' ? 'warn' : ''}">${o.state_code}</span></td>
            <td>${o.created}</td>
            <td><a href="${ctx}/observations/${o.id}">查看</a></td>
          </tr>
        </c:forEach>
      </table>
    </div>
  </section>

  <section class="card">
    <h2>单位一览（管理员维护单位及管理者授权）</h2>
    <form class="form" method="post" action="${ctx}/admin/units" style="margin-bottom:14px">
      <p class="actions">
        <label style="margin:0">单位代码<input name="orgCode" required maxlength="50" placeholder="例如 forest" style="width:180px"></label>
        <label style="margin:0">单位名称<input name="name" required maxlength="100" style="width:200px"></label>
        <label style="margin:0">简介<input name="intro" maxlength="300" style="width:260px"></label>
        <button type="submit">新建单位</button>
      </p>
    </form>
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr><th>代码</th><th>名称</th><th>简介</th><th>成员数</th><th>任务数</th></tr>
        <c:forEach var="u" items="${units}">
          <tr>
            <td>${u.org_code}</td>
            <td>${u.name}</td>
            <td>${u.intro}</td>
            <td>${u.member_count}</td>
            <td>${u.task_count}</td>
          </tr>
        </c:forEach>
      </table>
    </div>
  </section>

  <section class="card">
    <h2>专家申请</h2>
    <c:forEach var="ap" items="${applies}">
      <div class="row">
        <span><strong>${ap.username}</strong><small class="meta">${ap.direction} · ${ap.intro} · ${ap.state_code}</small></span>
        <c:if test="${ap.state_code == 'PENDING'}">
          <form class="inline" method="post" action="${ctx}/admin/applies/${ap.id}/review">
            <input type="hidden" name="approve" value="true">
            <button type="submit">通过</button>
          </form>
          <form class="inline" method="post" action="${ctx}/admin/applies/${ap.id}/review">
            <input type="hidden" name="approve" value="false">
            <button class="secondary" type="submit">退回</button>
          </form>
        </c:if>
      </div>
    </c:forEach>
    <c:if test="${empty applies}"><p class="meta">没有专家申请。</p></c:if>
  </section>

  <section class="card">
    <h2>物种条目修改建议（专家提交，审核后更新公开资料）</h2>
    <c:forEach var="g" items="${suggestions}">
      <div class="row">
        <span>
          <strong>${g.species_cn}</strong>
          <small class="meta">建议修改「${g.field_name == 'clue' ? '识别要点' : (g.field_name == 'habitat' ? '生境' : '资料来源')}」：
            ${g.new_text}</small>
          <small class="meta">${g.suggester} · ${g.created} ·
            <span class="status">${g.state_code}</span>
            <c:if test="${not empty g.review_note}"> · ${g.review_note}</c:if>
          </small>
        </span>
        <c:if test="${g.state_code == 'PENDING'}">
          <form class="inline" method="post" action="${ctx}/admin/suggestions/${g.id}/review">
            <input type="hidden" name="approve" value="true">
            <button type="submit">采纳</button>
          </form>
          <form class="inline" method="post" action="${ctx}/admin/suggestions/${g.id}/review"
                onsubmit="var n=prompt('退回原因（可空）：');if(n===null)return false;this.querySelector('input[name=note]').value=n">
            <input type="hidden" name="approve" value="false">
            <input type="hidden" name="note" value="">
            <button class="secondary" type="submit">退回</button>
          </form>
        </c:if>
      </div>
    </c:forEach>
    <c:if test="${empty suggestions}"><p class="meta">暂无修改建议。</p></c:if>
  </section>

  <section class="card">
    <h2>最近操作日志</h2>
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr><th>操作人</th><th>动作</th><th>时间</th></tr>
        <c:forEach var="l" items="${data.logs}">
          <tr><td>${l.who}</td><td>${l.action_name}</td><td>${l.created}</td></tr>
        </c:forEach>
      </table>
    </div>
  </section>
<%@ include file="common/footer.jspf" %>
