# 本地物种识别

图像编码器来自 [Xenova/clip-vit-base-patch32](https://huggingface.co/Xenova/clip-vit-base-patch32/blob/main/onnx/vision_model_quantized.onnx)，源模型为 [OpenAI CLIP](https://github.com/openai/CLIP)。权重随附 MIT 许可。图像编码器文件的 SHA-256 与模型库发布的 LFS 对象一致。

`583fd1110a514667812fee7d684952aaf82a99b959760c8d7dca7e0ab9839299`

`tools/species.txt` 列出 30 个候选物种及其英文提示。构建时使用同一模型的文本塔，将多条提示分别归一化并取均值，再归一化，得到 `src/main/resources/clip-text-vectors.json`。运行时 Java 读取照片像素，用 ONNX Runtime 执行图像编码，对比图文向量的余弦相似度。另设三个库外描述，用于提示画面可能不在候选范围。相似度和差值阈值仅用于教学提示，未经物种级准确率标定。

照片作者、许可、物种来源与每张原图的地址保存在 `src/main/resources/catalog.json`，也可在应用底部“图像来源与模型说明”逐张查看。教学照片保留各自许可，与模型许可分开适用。
