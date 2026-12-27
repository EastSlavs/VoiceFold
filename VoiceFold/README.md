# 录音轻压 1.0

用户流程为选择录音、选择输出目录、导出。导出目录使用安卓系统的持久授权，原录音只读。系统不允许选择下载根目录时，可先新建子文件夹。应用不含网络权限。建议在手机本地操作。第三方文件提供程序可能自行同步其管理的文件。

## 功能

- 输入由 FFmpeg 探测，覆盖常见的 PCM WAV、MP3、M4A、AAC、FLAC、Ogg、Opus、AMR、部分 WMA 等。对带保护、损坏或未编入解码器的文件会提示错误。多音轨文件只处理主要音轨。
- M4A（AAC）、MP3（LAME）、Opus（Ogg）和 FLAC 可选。自动模式根据文件时长、目标大小、声道选择码率，长录音低于人声码率下限时分段。Opus 用 48 kHz，FLAC 最多双声道、24 位、192 kHz。采样率、位深或声道发生变化时无法承诺与输入逐位相同。播放器试听能力取决于手机。
- 默认每份小于 95,000,000 字节。可选 1 至 100 MB。实时统计封装进度并留尾部开销，在接近限制时优先在停顿处分段。每段独立封装，保存前检查实际字节数。时间分段和大小限制同时开启时，先达到的条件生效。保留原录音，不覆盖已有结果。
- 可选剪静音默认关闭。音量检测使用约 10 毫秒窗口，默认阈值 -45 dBFS，连续 3 秒，保留首尾合计 0.5 秒。低声讲话仍可能被误判，建议试听。此功能会改变时间轴。全程被判定为长静音时中止并提示检查阈值。
- 可寻址的本地录音直接从文件描述符读取。只有不可寻址的输入需要额外复制。导出前需要为压缩结果和目标文件保留可用空间。用户取消时尝试删除本次生成的文件。若被系统强制结束，不保证恢复进度，目标目录也可能保留未写完的文件。

## 构建

源码包包括应用源码、脚本、测试和依赖的原始源码压缩包。构建需要 Linux x86_64、JDK 17 或 21、Android Build Tools 35.0.0、Android SDK Platform 35、Android NDK r28c、gcc/g++、make、pkg-config、tar、xz、zip 等。解压后保持 VoiceFold 与 deps 目录相邻。

```bash
cd VoiceFold
export SDK_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export BT="$ANDROID_HOME/build-tools/35.0.0"
export NDK="$ANDROID_HOME/ndk/28.2.13676358"
bash prepare.sh
bash build-libs.sh arm64
bash link.sh arm64
bash build-apk.sh arm64
```

输出在 build/apk-arm64/VoiceFold.apk。首次构建会在项目目录外的 private 子目录生成新的本地签名文件。请妥善保管签名文件与口令，切勿发布。分发包不包含签名私钥。自行编译产生的不同签名不能直接覆盖另一个签名的同包名应用。可分别设置 KEYSTORE、KSPASSFILE 指定另一个签名文件和口令文件。构建模拟器版本可把最后三步的 arm64 改为 x86_64。

## 测试

桌面端与安卓端共用 native/engine.cpp。桌面测试需 Python 3、FFmpeg、ffprobe。长文件测试会生成 125 分钟的合成信号并验证码率、分段大小、时长和解码结果。

```bash
bash build-libs.sh host
bash link.sh host
python3 tests/check.py --long
QEMU=/usr/bin/qemu-aarch64 bash tests/arm64.sh
```

## 依赖和许可

音频库通过 JNI 调用，界面由 Android SDK 和 Java 实现。FFmpeg 8.1.4、LAME 3.100、Opus 1.6.1 的版权和完整许可见 assets/licenses.txt 及随附原始源码。构建脚本在编译前以 Opus 所带的新版 config.sub 更新 LAME 的构建辅助文件。未开启 GPL、非自由组件或 FFmpeg 网络模块。可修改或替换任一音频依赖后重新编译和链接，允许为调试这些修改而进行反向工程。请在重新编译前移除对应 build 子目录里的旧构建产物。
