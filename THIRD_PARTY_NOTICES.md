# 第三方资源与上游声明

## 原生 Compose 界面与参考

**0.19.82 起**，原生界面采用 AndroidX **Material 3 Expressive**（Compose BOM / Material3）、`androidx.graphics:graphics-shapes` 与平台原生动效规范构建，不再依赖 Glasmio 玻璃库。

历史版本 `0.19.78–0.19.81` 曾使用 MeiloX 所引用的 Glasmio 开源组件模块，相关历史来源声明保留于 [Glasmio 来源](third_party/glasmio/SOURCES.md)。

番茄专注底栏浮窗、统计模块与可变排印参考了 [nsh07/Tomato](https://github.com/nsh07/Tomato)（GPL-3.0）。

## Google Sans Flex 字体

- 文件：`native/app/src/main/res/font/google_sans_flex_vf.ttf`
- Android 字体由原版 Google Sans Flex（SHA-256 `a9ac770798857d5e8ac593ced42b22e40a7c08cec98319f92b0eccc2783a77ba`）使用 fontTools 4.66.1 生成，保留全部字形和 OpenType 排版特性。重建命令为 `fonttools varLib.instancer original.ttf opsz=10:72 wdth=54:138 wght=300:950 ROND=0:88 slnt=-8:0 --no-recalc-timestamp -o google_sans_flex_vf.ttf`。这些区间覆盖界面字体、课表画布和专注计时数字使用的轴值。
- 第二阶段运行 `python native/tools/rebuild_google_sans_flex.py --source google_sans_flex_vf.ttf`，移除当前界面轴组合不会用到的增量，并压紧字距表。适用范围见 [重建及验证说明](native/tools/GoogleSansFlex.md)。
- 来源：https://github.com/google/fonts / https://github.com/googlefonts/googlesans-flex
- 许可证：SIL Open Font License 1.1，全文见 [GoogleSansFlex-LICENSE](native/app/src/main/assets/legal/GoogleSansFlex-LICENSE) 并内置于应用关于页面法律资产中。

旧账号兼容复用 flutter_secure_storage 9.2.4 的 MIT Java 存储与加密实现，见 [来源与许可](third_party/flutter_secure_storage/SOURCES.md)。

成绩单 PDF 的 Android 13/14 文字搜索使用 [PdfBox-Android 2.0.27.0](https://github.com/TomRoush/PdfBox-Android)，Copyright (c) PdfBox-Android contributors，遵循 [Apache License 2.0](https://github.com/TomRoush/PdfBox-Android/blob/master/LICENSE)。Xachet 修改了资源加载器和打包规则，将 CMap 无损合并并按需还原。Android 15 及以上直接使用系统 PdfRenderer 文字接口。

## Sachet

- 来源：https://github.com/wyvern1723/sachet
- 作者：wyvern1723
- 许可证：MIT
- 上游版权：Copyright (c) 2025 wyvern1723
- 原有代码、图标与工程资源来源于 Sachet，保留上游版权及许可全文，见 [LICENSE-MIT](LICENSE-MIT)。
- Xachet 修改版权：Copyright (c) 2026 Pluvist (Xachet modifications)。

## Noto Serif SC 标题字体

- 文件：`assets/fonts/NotoSerifSC-Titles.ttf`（标题用子集）
- 来源：https://github.com/notofonts/noto-cjk
- 版权：(c) 2017-2024 Adobe (http://www.adobe.com/).（与字体内嵌版权一致）
- 许可证：SIL Open Font License 1.1，全文见 [字体许可证](assets/fonts/NotoSerifSC-LICENSE.txt)。
- 字体遵循其独立许可证，不改为 MIT。可选衬线标题使用该字体，默认标题使用系统无衬线字体。

## 公开资源范围

早期本地试验使用的 Anthropic 专有字体不包含在公开源码或新构建中。参考 Miuix 的视觉思路由 Flutter 代码实现，没有直接引入 Miuix Compose 库。

Flutter 及 pubspec.yaml 中的依赖遵循各自许可证；Flutter 构建生成的第三方许可信息可通过应用关于对话框的“查看许可”查看。本声明不改变这些依赖原有的许可条件。
## NexioSchedule 与 Kyant Backdrop

底栏尺寸、手势、弹簧及菜单变形逻辑移植自 HaoZai000/NexioSchedule，遵循 AGPL-3.0；着色器公式版权为 Copyright 2025 Kyant，遵循 Apache-2.0。修改者 Pluvist。源码版本、原文、许可全文和移植差异见 [来源说明](third_party/nexio/SOURCES.md)。

## HyperCeiler

原生 Compose 引导页于 2026-11-07 按 HyperCeiler `293cbc08d65fafe0179a49a7b0d7338261572b87` 的 provision 模块重写，保留其 AGPL-3.0 声明和原始布局参考。浅色流光使用原始 `glow.glsl` 与默认参数；2026-11-08 的深色版本按用户要求改为黑底蓝、紫、粉光晕。Xachet 的协议、账号、权限和小组件功能接入原有逻辑；按钮、箭头与主页展开使用 Glasmio 控件和 LiquidMenuMorphMotion，并未包含系统专属 `fan.transition` 库，详见 [来源与差异](third_party/hyperceiler/SOURCES.md)。

首次账号引导布局转写自 ReChronoRain/HyperCeiler，Copyright (C) 2023-2026 HyperCeiler Contributions，AGPL-3.0。原始XML、固定提交和适配说明保存在 [来源目录](third_party/hyperceiler/SOURCES.md)。品牌改为Xachet，仅保留账号步骤，保留原glow.glsl与GlowPainter默认参数，转写为Flutter着色器；未包含其系统专属活动动画库。来源控件捕获与展开入口另参考同一提交的 StartupFragment.java / ViewUtils.java；Flutter 版本保持目标页面原尺寸，通过完整控件边缘揭示下一页，时长和曲线为本项目适配参数。

## MeiloX 原生底栏滚动逻辑

原生版的滚动收纳驱动适配自 NEORUAA/MeiloX（GPL-3.0），保留来源、版本与许可全文，见 [来源说明](third_party/meilox/SOURCES.md)。修改者 Pluvist；音乐活动内容替换为课程状态。

## Kyant0/Shapes

原生界面的窗口、卡片、菜单与 bar 使用 Kyant0/Shapes 1.2.1 的连续圆角轮廓，按 Apache-2.0 分发。依赖坐标和适配说明见 [Shapes 来源](third_party/shapes/SOURCES.md)。

## Cresto and MiSans (native app)

Page motion is adapted from Nevodev/Cresto (Apache-2.0), revision 74564563a686106d76d7d9a403dd994a4fbcb6a7. The former Cresto-based guide was replaced by the HyperCeiler adaptation on 2026-11-07; existing application/tab motion remains. See third_party/cresto/SOURCES.md and LICENSE. The app includes the Apache license and credits in About.

When the device provides MiSans VF as a system font, Xachet uses it for CJK fallback. MiSans fonts are copyright © 2020–2025 Beijing Xiaomi Mobile Software Co., Ltd. All Rights Reserved. The license and source information for the font shipped in prior Xachet builds are retained in `third_party/misans/`. The About page credits MiSans.
