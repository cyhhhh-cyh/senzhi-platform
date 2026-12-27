# 森知 · 野生动植物识别与知识服务平台

北京林业大学 Java Web 技术课程设计（任务书题目一）小组项目。系统兼顾普通公众的识图/知音、图鉴科普、社区交流、专家问答，以及单位/项目/作业区/任务/现场采集/验收导出的野外调查协作流程。

## 技术栈

- 后端：Java 17、Spring Boot 3.5.8（war，内嵌 Tomcat）、Spring MVC、Spring AOP、MyBatis（注解 Mapper）+ JdbcTemplate、声明式事务
- 数据库：MySQL 8.4（库名 `senzhi`，账号 `senzhi`，密码 `123456`）
- 页面：JSP + JSTL + EL 服务端渲染，本地 JavaScript / CSS / 本地 Leaflet 地图，无前端构建步骤
- 识别：ONNX Runtime 本地推理 CLIP ViT-B/32（INT8）模型（`models/clip-vision-int8.onnx`）
- 移动端：`android/` Android WebView 容器工程（系统选图 + GPS 定位桥接）
- 课程基础组件：Servlet（PreferenceServlet）、JSP + JavaBean + JDBC PreparedStatement（观察手记 Notebook）、过滤器（BrowserHeaders、SessionGuard）、AOP 操作日志（Audit）

## 目录结构

| 路径 | 说明 |
| --- | --- |
| `src/main/java/cn/senzhi/` | 后端源码（账号权限、`NatureApi`、`FieldApi`、识图/知音、社区、知识、系统管理后台等） |
| `src/main/resources/schema.sql` | MySQL 建表脚本（38 张表，`IF NOT EXISTS` 可重复执行） |
| `src/main/resources/application.properties` | 端口 18761、数据源（默认 `senzhi/123456`）、JSP 前缀后缀等 |
| `src/main/resources/static/` | 样式、脚本、本地 Leaflet 与演示照片/音频 |
| `src/main/webapp/WEB-INF/jsp/` | 全部 JSP 页面 |
| `src/main/resources/catalog.json`、`taxon.json`、`chat-qa.json` | 30 种物种、120 个分类节点、20 组问答样例 |
| `scripts/start.ps1`、`stop.ps1`、`fetch-model.ps1` | 启动、停止、模型校验下载 |
| `启动森知.cmd`、`停止森知.cmd` | 一键启动/停止（内部调用 scripts） |
| `tools/` | 接口冒烟与页面/业务回归脚本、Android 构建脚本、素材准备脚本 |
| `android/` | 移动端 Android WebView 容器源代码 |
| `models/` | CLIP 模型来源与许可说明（模型文件 `clip-vision-int8.onnx` 随提交包放在此目录） |
| `reset_demo.sql` | 演示数据一键复位脚本（任务、作业区、项目、采集、验收、日志等） |
| `试传照片/`、`试传音频/` | 演示用样例媒体及来源说明 |

## 环境要求

- Windows 10/11 x64
- JDK 17（classpath 编译运行）、Maven 3.6+
- MySQL Server 8.4（默认 `127.0.0.1:3306`，数据库账号 `senzhi`，密码 `123456`）
- 移动端构建可选：Android SDK（`android.jar` 与 `build-tools`）
- 测试脚本：Python 3 + requests

## 数据库初始化

1. 启动 MySQL 8.4（数据目录可用 `mysql/my.ini` 模板，本机示例为 `D:\senzhi-mysql\my.ini`）。
2. 创建数据库与账号（密码按课程要求统一为 `123456`）：

```sql
CREATE DATABASE IF NOT EXISTS senzhi CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'senzhi'@'127.0.0.1' IDENTIFIED BY '123456';
GRANT ALL PRIVILEGES ON *.* TO 'senzhi'@'127.0.0.1';
FLUSH PRIVILEGES;
```

3. 初始化数据二选一：
   - 直接启动应用：`spring.sql.init.mode=always` 会自动执行 `schema.sql` 建表，`FieldSchemaInit` 幂等补列，`SeedData` 写入演示账号、30 种物种、分类树、知识关系、任务等种子数据；
   - 或在已建好的空库导入完整初始化脚本（提交包中的 `03_数据库脚本/senzhi_init.sql`）。

> 旧版本数据库启动时会由 `FieldSchemaInit` 自动补齐新增列与新表，无需手工改表。
> 演示数据被改乱后可执行 `reset_demo.sql` 复位任务/作业区/项目/采集/验收/日志等演示数据。

## 构建与启动

```powershell
# 首次构建前如缺少模型文件，可执行（需联网或使用 -From 指定本地模型路径）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/fetch-model.ps1

# 编译打包
mvn clean package -DskipTests
New-Item -ItemType Directory -Force dist | Out-Null
Copy-Item target/senzhi.war dist/senzhi.war
```

启动方式（任选其一）：

1. 双击项目根目录 **启动森知.cmd**（推荐）：自动检查/启动 MySQL、运行 `dist/senzhi.war`、等待 `/api/bootstrap` 就绪并打开 `http://127.0.0.1:18761`；停止双击 **停止森知.cmd**。
2. 命令行：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start.ps1`（加 `-NoBrowser` 不自动打开浏览器）；项目路径含中文时脚本会自动用 `subst` 映射临时英文盘符以兼容 JVM/ONNX 原生库，停止时自动清理。
3. 在 IDEA 中运行 `cn.senzhi.SenzhiApplication` 的 `main`，或手动执行 `java -jar dist\senzhi.war`。首次启动会自动建表并写入种子数据。

常用环境变量：`SENZHI_PORT`（默认 18761）、`SENZHI_URL`（默认 `jdbc:mysql://127.0.0.1:3306/senzhi?...`）、`SENZHI_DB_USER`、`SENZHI_DB_PASSWORD`（默认 123456）、`SENZHI_DATA`（上传目录，默认 `./var`）、`SENZHI_MODEL`（模型路径，默认 `./models/clip-vision-int8.onnx`）。

## 演示账号

所有演示账号登录密码均为 `SenZhi2026!`（与数据库连接密码 `123456` 不同）；前台注册只能创建观察者账号。

| 角色 | 账号 | 单位 | 说明 |
| --- | --- | --- | --- |
| 观察者 | `observer` / `observer2` | public / wetland | 识图知音、提交观察、收藏、社区发帖、问答、申请专家 |
| 鉴定专家 | `expert` / `expert2` | campus / wetland | 观察复核、专家问答、物种资料建议 |
| 调查队员 | `ranger` / `ranger2` | campus / wetland | 接收任务、现场定位采集、提交验收、拒收 |
| 带队人（单位管理者） | `manager` / `manager2` | campus / wetland | 管理本单位项目、作业区/分区、任务发布分派、验收导出 |
| 管理员（含超级管理员） | `admin` / `sysadmin` | campus | 系统概览、账号与权限管理、专家审核、内容审核、样本/物种、日志、数据库浏览 |

## 移动端（Android WebView 容器工程）

`android/` 为无需 Gradle 的轻量 Android 工程（`AndroidManifest.xml`、`res/`、`MainActivity.java`），通过 `tools/build_android.py` 使用 Android SDK 的 `android.jar` 与 `build-tools` 编译签名 APK：

```powershell
python tools/build_android.py --jdk "D:\jdk17\jdk17-link" --platform "<Android SDK>\platforms\android-33\android.jar" --tools "<Android SDK>\build-tools\33.0.2" --work build-tmp
```

真机调试：`adb install -r dist/senzhi-mobile.apk`，`adb reverse tcp:18761 tcp:18761`；Android 模拟器在应用连接设置中填写 `http://10.0.2.2:18761`。桌面端页面与移动端共用同一后端、数据与权限规则。

## 测试（独立 QA 库）

```powershell
# 重置独立测试库（密码 123456）
& 'C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe' -h 127.0.0.1 -u senzhi -p123456 -e "DROP DATABASE IF EXISTS senzhi_qa; CREATE DATABASE senzhi_qa CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"

# 启动 QA 实例（18762 端口，使用 senzhi_qa）
$env:SENZHI_PORT='18762'
$env:SENZHI_URL='jdbc:mysql://127.0.0.1:3306/senzhi_qa?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:SENZHI_RUN_DIR=(Join-Path $PWD 'var-qa-final'); $env:SENZHI_DATA='./var-qa-data'
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start.ps1 -NoBrowser

# 依次执行五套回归（在全新 QA 库上全部通过）
$env:PYTHONIOENCODING='utf-8'
python -X utf8 tools/smoke.py --url http://127.0.0.1:18762
python -X utf8 tools/jsp-pages.py http://127.0.0.1:18762
python -X utf8 tools/community-regression.py http://127.0.0.1:18762
python -X utf8 tools/taskbook-gaps.py http://127.0.0.1:18762
python -X utf8 tools/taskbook-gaps2.py http://127.0.0.1:18762

# 停止 QA 实例
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/stop.ps1
```

更详细的部署、演示与测试说明见 `部署与演示说明.md` 与提交包中的 `04_部署说明/`、`06_测试材料/`。
