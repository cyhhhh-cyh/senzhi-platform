package cn.senzhi.identify;

/** 识别任务的 JavaBean。MyBatis 填充属性，JSP 使用 getter 读取。 */
public class IdentifyTask {
  private String id;
  private String ownerId;
  private String taskType;
  private String fileName;
  private String mime;
  private String sampleId;
  private String note;
  // 辨识本身的处理状态，例如待处理、成功或失败。
  private String statusCode;
  private String errorMessage;
  private String resultJson;
  private String soundTaskId;
  // 保存为观察后才有关联的观察编号。
  private String observationId;
  // 专家复核的进度来自关联观察，例如待专家复核或专家已确认。
  private String reviewState;
  private String created;
  private boolean restartable;
  private boolean legacySound;
  // 可选经纬度：上传时填写，保存观察时写入 observation 表。
  private Double lat;
  private Double lng;

  public Double getLat() {
    return lat;
  }

  public void setLat(Double lat) {
    this.lat = lat;
  }

  public Double getLng() {
    return lng;
  }

  public void setLng(Double lng) {
    this.lng = lng;
  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getOwnerId() {
    return ownerId;
  }

  public void setOwnerId(String ownerId) {
    this.ownerId = ownerId;
  }

  public String getTaskType() {
    return taskType;
  }

  public void setTaskType(String taskType) {
    this.taskType = taskType;
  }

  public String getFileName() {
    return fileName;
  }

  public void setFileName(String fileName) {
    this.fileName = fileName;
  }

  public String getMime() {
    return mime;
  }

  public void setMime(String mime) {
    this.mime = mime;
  }

  public String getSampleId() {
    return sampleId;
  }

  public void setSampleId(String sampleId) {
    this.sampleId = sampleId;
  }

  public String getNote() {
    return note;
  }

  public void setNote(String note) {
    this.note = note;
  }

  public String getStatusCode() {
    return statusCode;
  }

  public void setStatusCode(String statusCode) {
    this.statusCode = statusCode;
  }

  public String getErrorMessage() {
    return errorMessage;
  }

  public void setErrorMessage(String errorMessage) {
    this.errorMessage = errorMessage;
  }

  public String getResultJson() {
    return resultJson;
  }

  public void setResultJson(String resultJson) {
    this.resultJson = resultJson;
  }

  public String getSoundTaskId() {
    return soundTaskId;
  }

  public void setSoundTaskId(String soundTaskId) {
    this.soundTaskId = soundTaskId;
  }

  public String getObservationId() {
    return observationId;
  }

  public void setObservationId(String observationId) {
    this.observationId = observationId;
  }

  public String getReviewState() {
    return reviewState;
  }

  public void setReviewState(String reviewState) {
    this.reviewState = reviewState;
  }

  public String getCreated() {
    return created;
  }

  public void setCreated(String created) {
    this.created = created;
  }

  public boolean isRestartable() {
    return restartable;
  }

  public void setRestartable(boolean restartable) {
    this.restartable = restartable;
  }

  public boolean isLegacySound() {
    return legacySound;
  }

  public void setLegacySound(boolean legacySound) {
    this.legacySound = legacySound;
  }

  /** 根据任务类型判断页面要展示录音播放器还是图片。 */
  public boolean isSound() {
    return "SOUND".equals(taskType);
  }

  /** 将任务类型代码转成 JSP 里显示的中文名称。 */
  public String getTypeName() {
    return switch (taskType) {
      case "ANIMAL" -> "动物识别";
      case "PLANT" -> "植物识别";
      case "INDIVIDUAL" -> "动物个体比对";
      case "COUNT" -> "无人机影像计数";
      case "SOUND" -> "声音辨识";
      default -> taskType;
    };
  }

  /** 给结果页和历史页显示中文的辨识任务状态。 */
  public String getStatusName() {
    return switch (statusCode) {
      case "PENDING" -> "待处理";
      case "RUNNING" -> "处理中";
      case "SUCCEEDED" -> "成功";
      case "FAILED" -> "失败";
      default -> statusCode;
    };
  }

  /** 给观察详情和历史页显示中文的复核状态。 */
  public String getReviewName() {
    if (reviewState == null) {
      return "未保存为观察";
    }
    return switch (reviewState) {
      case "PENDING" -> "待专家复核";
      case "MORE" -> "需补充材料";
      case "CONFIRMED" -> "专家已确认";
      case "UNRESOLVED" -> "暂无法确定";
      default -> "已保存为观察";
    };
  }
}
