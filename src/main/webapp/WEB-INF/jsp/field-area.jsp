<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="新建作业区"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>新建作业区</h1>
  <section class="card">
    <form class="form" method="post" action="${ctx}/field/areas">
      <label>作业区名称<input name="name" required maxlength="100" placeholder="水岸湿地样地"></label>
      <label>生境描述<input name="habitat" maxlength="200" placeholder="例如：浅水湿地，芦苇与香蒲"></label>
      <label>边界类型
        <select name="type">
          <option value="rect">矩形（两个对角点）</option>
          <option value="circle">圆形（圆心半径）</option>
          <option value="polygon">多边形（顶点列表）</option>
        </select>
      </label>
      <label>对角点1 纬度<input name="lat1" type="number" step="any" placeholder="矩形必填"></label>
      <label>对角点1 经度<input name="lng1" type="number" step="any"></label>
      <label>对角点2 纬度<input name="lat2" type="number" step="any"></label>
      <label>对角点2 经度<input name="lng2" type="number" step="any"></label>
      <label>圆形半径（米，10-5000）<input name="radius" type="number" step="any"></label>
      <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）<textarea name="vertices" rows="4"></textarea></label>
      <label>中心点纬度<input name="centerLat" type="number" step="any" required></label>
      <label>中心点经度<input name="centerLng" type="number" step="any" required></label>
      <p class="meta">按所选边界类型填写对应参数即可，中心点只用于地图定位视图。</p>
      <button type="submit">建档</button>
    </form>
  </section>
<%@ include file="common/footer.jspf" %>
