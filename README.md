# Idea Pills · 闪电胶囊

在任意应用旁边拉出一列彩色胶囊，记下一句话，再回到刚才的页面。

Idea Pills 是一款用 Kotlin 和 Android 原生 View 编写的速记应用，交互灵感来自 Smartisan OS 的闪念胶囊。项目独立开发，与锤子科技无隶属关系。

| 侧边队列 | 展开胶囊 | 编辑正文 |
| :---: | :---: | :---: |
| <img src="docs/panel.png" width="235" alt="从右边缘拉出的胶囊队列"> | <img src="docs/expanded.png" width="235" alt="展开后查看原音和文字"> | <img src="docs/edit.png" width="235" alt="编辑文字与颜色"> |

截图使用 RC14 模拟器演示数据。当前版本为 **1.0.0-rc18**，仍在测试。

## 使用

- **侧边入口**　在首页开启侧边入口，按提示启用无障碍服务。从屏幕右边缘向左拉，松手打开。向右滑收起，上下拖动可以调整入口位置。
- **快速记录**　按住说话，松手保存原音。可选长按音量加键速记，也能输入文字或从其他应用分享图片和文字。
- **整理**　点胶囊展开，修改文字或颜色，回放原音。支持搜索、拖动排序、归档、回收站和批量操作。
- **迁移**　在设置中导出或恢复 ZIP。备份包含原音、图片和回收站，**没有加密**。恢复时按记录 ID 跳过重复项。

## 从源码构建

使用 JDK 21、Android SDK Platform 37 和仓库中的 Gradle Wrapper。在 Android Studio 打开项目，或在命令行设置 ANDROID_HOME 指向 SDK。首次构建需要联网获取 Gradle 和依赖。

| 版本 | 系统 | 语音功能 |
| --- | --- | --- |
| 轻量版 local | Android 10+ | 录音与回放，无内置识别引擎 |
| 标准版 standard | Android 11+ ARM64 | 内置引擎，在设置中按需下载或导入普通话语音包 |
| 内置离线版 offline | Android 10+ ARM64 | 内置引擎与普通话模型 |

轻量版无需准备模型。缺少模型目录时，单元测试会跳过一项需要真实模型文件的打包测试。运行以下命令生成 APK 并执行单元测试。

```sh
./gradlew :app:assembleLocal :app:testDebugUnitTest
```

另外两版使用 Python 3.9+ 下载固定版本的依赖，脚本按 [SHA-256 清单](tools/asr-sha256.txt) 校验后才写入目标位置。

```sh
# 标准版
python3 tools/fetch-asr.py --engine-only
./gradlew :app:assembleStandard

# 内置离线版
python3 tools/fetch-asr.py
./gradlew :app:assembleOffline :app:testDebugUnitTest
```

APK 位于 `app/build/outputs/apk/<版本>/`。以上构建均使用开发机的调试签名。不同签名无法直接覆盖安装，切换签名前请先备份数据。卸载应用会清除私有数据。

## 权限与数据

- 录音时使用麦克风。普通话模型在设备上运行。只有标准版声明网络权限，用于按用户操作从 Hugging Face 获取语音包。
- 侧边入口与音量键速记共用可选的无障碍服务，可分别关闭。服务不申请读取窗口内容的能力。只在应用内记事时无需开启此服务。
- 文字、原音和图片保存在应用私有目录。导出备份或主动分享时，内容会交给用户选择的位置或应用。

## 测试进展

RC18 在模拟器上通过 2,100 条记录的 100 次侧栏开关测试。首屏 12 行的视图数从 87 降到 63。开启侧边服务后，另一次测试开关 5 次、熄屏约一分钟，进程 PSS 为 34.44 MiB，仍高于 30 MiB 目标。模拟器数据不能推算真机续航。部分系统长时间锁屏后可能延迟恢复侧边入口。

欢迎提交 Issue。请注明机型、Android 版本、安装版本及复现步骤，避免上传私人录音、备份或未脱敏的日志。

## 许可

项目原创代码使用 [MIT 许可](LICENSE)。Gradle Wrapper 沿用 Gradle 的 Apache-2.0 许可。可选语音组件采用各自的上游许可，详见 [来源](app/src/offline/assets/notices/SOURCES.txt)、[sherpa-onnx](app/src/offline/assets/notices/sherpa-onnx.txt)、[Zipformer 中文模型](app/src/offline/assets/notices/model.md) 和 [ONNX Runtime](app/src/offline/assets/notices/onnxruntime.txt)。
