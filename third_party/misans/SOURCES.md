# MiSans variable font

This application uses MiSans fonts. Copyright © 2020–2025 Beijing Xiaomi Mobile Software Co., Ltd. All Rights Reserved.

- Official download page: https://hyperos.mi.com/font/en/download/
- Official archive: https://hyperos.mi.com/font-download/MiSans.zip
- Original archive member: `MiSans/可变字体/MiSansVF.ttf`
- Previous application resource (unchanged in those releases): `native/app/src/main/res/font/misans_vf.ttf`
- Version: 4.009
- SHA-256: `0ddef90648998900175cfdca9a6f087a2544c182f130b0ad4f7e94a03a115e79`
- Weight axis: 150–700, default 330.
- License: Xiaomi MiSans Font Intellectual Property License Agreement, retained in `LICENSE.pdf`.

Current builds load `/system/fonts/MiSansVF.ttf` when available and use Android's system sans-serif fallback otherwise. The CJK weight is clamped to the MiSans axis range on devices that provide it.
