# Wooden Fish 木鱼

![Wooden Fish](docs/poster-en.jpg)

**English** · [中文](#中文)

A life-size wooden fish and a mallet on your desk. Knock it: a clear wooden tock, and "Merit +1" floats up. Or follow
the little lamp for 32 beats and see how steady you are.

PICO OS 6 Full Space app (Stage Mixed, passthrough; PICO Spatial SDK 6.1.9, Kotlin, SpatialUI). Offline, no account,
Chinese and English.

- **Place**: one press (trigger, pinch or [Place here]) puts the tray down on a spatial anchor; grab the tray any time
  to move it. It comes back to the same spot next time.
- **Knock**: a mallet rides on each controller, swing it down through the fish; or pick up the tray mallet with a
  pinch, tap with a fingertip, or just look at the fish and pinch. The middle is crisp, the sides are dull; harder is
  louder. Hand models give a little bounce and glow on contact, and the sound comes from the fish.
- **Three fish**: 12 / 15 / 19 cm, one pitch each. Every knock is a real CC0 recording, a different take each time.
- **Float words**: 12 rotating words in different colours and sizes; gold words at knock 10, 33 and 108.
- **Rhythm**: 60 / 90 / 120 bpm, four count-in blinks, 32 judged beats (your fixed delay is taken out), a score and a
  best per tempo.
- Mute, three volume steps, reduce motion, Chinese / English.

| | |
|---|---|
| ![Knock](docs/shot-en-01.jpg) | ![Free tap panel](docs/shot-en-02.jpg) |
| ![Knock 108](docs/shot-en-03.jpg) | ![Following the lamp](docs/shot-en-05.jpg) |
| ![Result](docs/shot-en-06.jpg) | ![Settings](docs/shot-en-07.jpg) |

Screenshots and the demo video were captured in the PICO emulator, driven by debug commands. They are not
recordings of real hand gestures.

### Install

Download `Muyu-v0.1.3.apk` from the [v0.1.3 release](https://github.com/kejing-dev/Muyu/releases/tag/v0.1.3)
(unsigned release build; sign it, or build your own debug APK with `./gradlew assembleDebug`), then:

```
adb install -r Muyu-v0.1.3.apk
pico-cli app launch io.embodit.muyufish
```

Sound credits (all CC0, freesound): [NOTICE](NOTICE). Developer notes, debug commands and the QA screenshot list:
[AGENTS.md](AGENTS.md).

---

## 中文

![木鱼](docs/poster.jpg)

桌上一只真实大小的木鱼，旁边一柄槌。敲一下，木鱼「咚」一声，头顶飘起一句「功德 +1」；想试试节奏，就跟着小纸灯敲 32 拍，看你稳不稳。

PICO OS 6 全沉浸应用（Full Space · Stage Mixed 透视；PICO Spatial SDK 6.1.9、Kotlin、SpatialUI），全离线、不需要账号，中英双语。

- **放下**：一按（扳机、捏合或 [放这儿]）就把托盘放在空间锚点上；随时抓住托盘拖到别处，下次打开还在那儿
- **敲**：手柄前端挂着槌，往木鱼上一挥就响；也可以捏起托盘上的槌敲、指尖往下点，或者看着木鱼捏一下。敲正中脆、敲两边闷，越用力越响；手模型碰到木鱼会轻弹、亮一圈光，声音从木鱼的位置发出来
- **三只木鱼**：清 12 厘米、润 15 厘米、沉 19 厘米，各一个音高；每一下都是 CC0 真实敲击录音，随机换一段、不连着重复
- **飘字**：12 句轮流换颜色和大小，第 10、33、108 下出金字
- **跟拍**：每分钟 60 / 90 / 120 拍，四下预备，判 32 拍（扣掉你的固定延迟），出分数，每档记最好成绩
- 静音、三档音量、减少动态、中文 / English

| | |
|---|---|
| ![敲一下](docs/shot-01.jpg) | ![自由敲](docs/shot-02.jpg) |
| ![第 108 下](docs/shot-03.jpg) | ![跟拍中](docs/shot-05.jpg) |
| ![结果](docs/shot-06.jpg) | ![设置](docs/shot-07.jpg) |

截图和演示视频都在 PICO 模拟器里用调试命令驱动拍摄，**非真实手势录像**。

### 安装

从 [v0.1.3 Release](https://github.com/kejing-dev/Muyu/releases/tag/v0.1.3) 下载 `Muyu-v0.1.3.apk`
（未签名的 release 包；需要自己签名，或用 `./gradlew assembleDebug` 自己出 debug 包），然后：

```
adb install -r Muyu-v0.1.3.apk
pico-cli app launch io.embodit.muyufish
```

声音来源（全部 freesound CC0）见 [NOTICE](NOTICE)；开发说明、调试命令、QA 截图清单见 [AGENTS.md](AGENTS.md)。
