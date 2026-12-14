// 文件先在当前页面预览，提交表单时才上传到服务器。
const maxPreviewBytes = 10 * 1024 * 1024;

for (const preview of document.querySelectorAll("[data-upload-preview]")) {
  const fileInput = preview.closest("form").querySelector('input[type="file"]');
  const media = preview.querySelector("img, audio");
  const caption = preview.querySelector("figcaption");
  const message = preview.querySelector(".preview-message");
  let previewUrl = null;

  function updatePreview() {
    // 换文件时释放上一次预览占用的地址。
    if (previewUrl) {
      media.removeAttribute("src");
      if (media instanceof HTMLAudioElement) {
        media.load();
      }
      URL.revokeObjectURL(previewUrl);
      previewUrl = null;
    }

    const file = fileInput.files[0];
    preview.hidden = !file;
    media.hidden = true;
    message.hidden = true;
    if (!file) {
      caption.textContent = "";
      return;
    }

    const size = file.size >= 1024 * 1024
      ? (file.size / (1024 * 1024)).toFixed(1) + " MB"
      : Math.ceil(file.size / 1024) + " KB";
    caption.textContent = file.name + " · " + size;
    if (file.size > maxPreviewBytes) {
      message.textContent = "文件超过 10 MB，请换一个文件。";
      message.hidden = false;
      return;
    }

    previewUrl = URL.createObjectURL(file);
    media.src = previewUrl;
    media.hidden = false;
  }

  media.addEventListener("error", function () {
    if (previewUrl) {
      media.hidden = true;
      message.textContent = "当前浏览器无法预览这个文件。";
      message.hidden = false;
    }
  });
  fileInput.addEventListener("change", updatePreview);
  updatePreview();
}
