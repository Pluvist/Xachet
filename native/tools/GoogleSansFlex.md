# Xachet 的 Google Sans Flex 修改版

Android 资源为 [google_sans_flex_vf.ttf](../app/src/main/res/font/google_sans_flex_vf.ttf)，来自
[Google Sans Flex](https://github.com/googlefonts/googlesans-flex) 和
[Google Fonts](https://github.com/google/fonts)。本次处理在仓库已有的轴范围裁剪基础上继续精简。

## 授权

Copyright 2015 The Google Sans Flex Authors (https://github.com/googlefonts/googlesans-flex)

字体内嵌版权为 “Copyright 2015 Google LLC. All Rights Reserved.”。
Google Sans 是 Google 的商标。随附许可的版权声明未指定 Reserved Font Name。
保留原字体的版权、商标、名称及许可元数据。此修改版继续按
[SIL Open Font License 1.1](../app/src/main/assets/legal/GoogleSansFlex-LICENSE)
分发。应用在“关于”页面提供该许可全文。再分发字体时须附版权声明和许可，
不得单独销售字体，也不得用原作者名义为修改版背书。

## 适用范围

保留原有的 541 个 Unicode 码点、686 个字形、全部 OpenType 特性和命名实例。
五个轴的范围不变，包括正体及斜体、`ss02`、`dlig` 和 `tnum` 所需的变化数据。

| 轴 | 范围 | 默认值 |
| --- | --- | --- |
| opsz | 10 至 72 | 18 |
| wdth | 54 至 138 | 100 |
| wght | 300 至 950 | 400 |
| ROND | 0 至 88 | 0 |
| slnt | −8 至 0 | 0 |

仅当 **opsz > 18 且 wdth < 100** 时，要求 **wght ≥ 400 且 ROND = 0**。
[SachetTypography.kt](../app/src/main/kotlin/com/pluvist/sachet/next/SachetTypography.kt)
中只有设备缺少系统 Roboto Flex 时使用的计时器回退进入这个区间，
对应 opsz 72、wdth 54、wght 760、ROND 0。
[SchedulePage.kt](../app/src/main/kotlin/com/pluvist/sachet/next/SchedulePage.kt)
的课表画布使用 opsz 10 至 12。字号缩放、顶栏过渡和斜体切换均不改变上述条件。

脚本删除在这些组合下系数恒为零的 3,023 个 gvar 元组、12 个 GDEF 区域和
2 个 HVAR 区域，并重新分组 GPOS 字距表。未对轮廓或字距取近似值。
**若新增的字体配置违反上述条件，应先恢复下方的输入字体或调整脚本并重新验证。**
在这些未使用的组合下，修改版的轮廓、进宽和字距可能与原版不同。

## 重建与核对

在仓库根目录运行以下命令。脚本通过 Git 读取固定版本的输入，校验 SHA-256 后再生成资源。
`--check` 只在内存中重建并与已检入字体逐字节比较，不检查 Kotlin 中新增的轴组合。

```sh
uv run --script native/tools/rebuild_google_sans_flex.py
uv run --script native/tools/rebuild_google_sans_flex.py --check
```

也可使用安装了 `fonttools==4.66.1` 的 Python 3.10 或更高版本直接运行脚本。
浅克隆可通过 `--source path/to/range-limited.ttf` 提供下表第二行对应的输入。
三个版本在各自提交中的资源路径均为 `native/app/src/main/res/font/google_sans_flex_vf.ttf`。

| 版本 | 字节数 | SHA-256 |
| --- | ---: | --- |
| 上游字体，提交 `f12788236033d48b020606ee25d09cbbcda3d453` | 3,910,784 | `a9ac770798857d5e8ac593ced42b22e40a7c08cec98319f92b0eccc2783a77ba` |
| 已限制轴范围的输入，提交 `c3680886ebc150e3076664c67d2fb56683711430` | 2,064,632 | `9a7ad94fcec1d3af1de9cb3d3b86674d1bc4984c5886b63912c692e307c90f3b` |
| 本脚本输出 | 1,919,864 | `04e5e5c019d68e23acb9926d5aa4873557d92c9b7760df82683cd959aa9d3620` |

如果只有上游原版，可在仅安装 `fonttools==4.66.1` 的环境中执行以下两步。
第一条命令生成中间文件。第二条命令才会写入 Android 资源。

```sh
fonttools varLib.instancer original.ttf opsz=10:72 wdth=54:138 wght=300:950 ROND=0:88 slnt=-8:0 --no-recalc-timestamp -o range-limited.ttf
python native/tools/rebuild_google_sans_flex.py --source range-limited.ttf
```

## 变更字体样式时的验证

检查 `SachetTypography.kt` 的字体配置、字重偏移及正斜体选择，再检查
`buildScheduleCanvasTypeface` 的调用参数。当前 17 个字体系列和 4 处画布调用
共使用 194 个不同的轴组合。对这些组合，FreeType 2.13.2 逐字形对照输入和输出，
在 13、32、84 像素下的 399,252 组位图、偏移和进宽均一致。HarfBuzz 15.0.0
核对了默认排版、`ss02` 与 `dlig` 组合以及 `tnum`，所有组合下数字均能等宽排列。

轴范围本身无法表达组合限制。例如将计时器回退从字重 760 改为 300，其他轴保持
opsz 72、wdth 54、ROND 0、slnt −8 时，实测 667 个字形的轮廓或进宽会与输入不同。
