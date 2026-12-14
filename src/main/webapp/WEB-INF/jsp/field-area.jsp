<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  新建作业区页面（马越乐负责的「作业区边界」模块的录入页）

  页面分两块：
    1) 上半部：新建作业区 —— 名称、生境、边界类型、边界参数、中心点
    2) 下半部：新建作业区分区 —— 给已有作业区再划一小块

  边界类型三种，参数完全不同：
    矩形 rect    → lat1/lng1 与 lat2/lng2 两个对角点
    圆形 circle  → radius 半径（米）
    多边形 polygon → vertices 文本，每行「纬度,经度」
  三种边界共用 work_area.boundary_json 一列存储，由后端按 type 分发校验。

  关键设计：每组输入框用 data-group="类型" 标注，
  由外部 field-area.js 按当前选项切换显示/隐藏，
  隐藏时同时取消 required（否则浏览器会拦住提交却看不到输入框）。
--%>
<c:set var="pageTitle" value="新建作业区"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>新建作业区</h1>
  <section class="card">
    <%-- 主表单：提交到 /field/areas，由 FieldController.newArea 接收后转调 FieldApi.createArea --%>
    <form class="form" method="post" action="${ctx}/field/areas" id="areaForm">
      <label>作业区名称<input name="name" required maxlength="100" placeholder="水岸湿地样地"></label>
      <label>生境描述<input name="habitat" maxlength="200" placeholder="例如：浅水湿地，芦苇与香蒲"></label>
      <label>边界类型
        <%-- id="boundaryType" 是 field-area.js 的挂载点：
             这个下拉框一变化，就调用 sync() 切换下方 data-group 的显隐 --%>
        <select name="type" id="boundaryType">
          <option value="rect">矩形（两个对角点）</option>
          <option value="circle">圆形（圆心半径）</option>
          <option value="polygon">多边形（顶点列表）</option>
        </select>
      </label>
      <%-- 矩形组：两个对角点。只在选「矩形」时显示 --%>
      <div data-group="rect">
        <label>对角点1 纬度<input name="lat1" type="number" step="any" placeholder="矩形必填"></label>
        <label>对角点1 经度<input name="lng1" type="number" step="any"></label>
        <label>对角点2 纬度<input name="lat2" type="number" step="any"></label>
        <label>对角点2 经度<input name="lng2" type="number" step="any"></label>
      </div>
      <%-- 圆形组：半径。只在选「圆形」时显示。后端限制 10-5000 米 --%>
      <div data-group="circle">
        <label>圆形半径（米，10-5000）<input name="radius" type="number" step="any"></label>
      </div>
      <%-- 多边形组：顶点文本。只在选「多边形」时显示。
           后端要求至少 3 个顶点、首尾必须闭合、面积 ≥ 1000 平方米、不能自交 --%>
      <div data-group="polygon">
        <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）<textarea name="vertices" rows="4"></textarea></label>
      </div>
      <%-- always 组：中心点永远显示，因为三种边界都不带中心点信息，
           而中心点是地图定位视图必需的。注意这里的 required 是硬编码的，
           这个组本来就不隐藏，所以不需要 JS 去动它 --%>
      <div data-group="always">
        <label>中心点纬度<input name="centerLat" type="number" step="any" required></label>
        <label>中心点经度<input name="centerLng" type="number" step="any" required></label>
      </div>
      <%-- 提示文字，由 field-area.js 的 sync() 按当前类型改写 --%>
      <p class="meta" id="areaHint">按所选边界类型填写对应参数即可，中心点只用于地图定位视图。</p>
      <button type="submit">建档</button>
    </form>
  </section>

  <h2>新建作业区分区</h2>
  <section class="card">
    <p class="meta">分区用于把作业区再划分（例如西区/东区），分区顶点必须全部落在父作业区边界内。</p>
    <%-- 分区表单：提交到 /field/subareas，由 FieldApi.createSubArea 处理 --%>
    <form class="form" method="post" action="${ctx}/field/subareas" id="subareaForm">
      <label>父作业区
        <%-- 下拉列表由 FieldController.newArea 查出来的 areas 渲染 --%>
        <select name="areaId" required>
          <option value="">选择作业区</option>
          <%-- c:forEach 是 JSTL 的循环标签，相当于 Java 的 for-each：
               遍历 areas 这个 List，每个元素取 id 和 name --%>
          <c:forEach var="a" items="${areas}">
            <option value="${a.id}">${a.name}</option>
          </c:forEach>
        </select>
      </label>
      <label>分区名称<input name="name" required maxlength="100" placeholder="西区林缘"></label>
      <label>边界类型
        <%-- id="subType" 是 field-area.js 的第二个挂载点。
             分区只有矩形和多边形两种（分区不支持圆形），
             但仍然复用同一个 sync() 函数 --%>
        <select name="type" id="subType">
          <option value="rect">矩形（两个对角点）</option>
          <option value="polygon">多边形（顶点列表）</option>
        </select>
      </label>
      <%-- 分区的矩形组 --%>
      <div data-group="rect">
        <label>对角点1 纬度<input name="lat1" type="number" step="any"></label>
        <label>对角点1 经度<input name="lng1" type="number" step="any"></label>
        <label>对角点2 纬度<input name="lat2" type="number" step="any"></label>
        <label>对角点2 经度<input name="lng2" type="number" step="any"></label>
      </div>
      <%-- 分区的多边形组 --%>
      <div data-group="polygon">
        <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）<textarea name="vertices" rows="4"></textarea></label>
      </div>
      <button type="submit">建档分区</button>
    </form>
  </section>

  <%-- defer：等 HTML 解析完再执行，确保能查到上面的元素。
       路径带 ${ctx} 是为了部署到子路径时也能正确加载 --%>
  <script defer src="${ctx}/field-area.js"></script>
<%@ include file="common/footer.jspf" %>
