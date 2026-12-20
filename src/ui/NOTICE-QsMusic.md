# 第三方声明 · QsMusic（MIT）

本模块（`:ui`）的玻璃材质观感与迷你播放器交互节奏（封面 56 dp、单行歌名、播放/暂停/下一首、点击展开）
在设计与交互层面参考了 **QsMusic / QsmCore** 项目（MIT License）。

- 参考范围：玻璃明度分层与内高光的视觉思路、迷你播放条的信息排布与点击区域划分。
- 实现范围：`:ui/design/GlassSurface.kt`、`:ui/components/MiniPlayerBar.kt` 为本次独立编写，
  **未拷贝** QsMusic/QsmCore 源码，也未整包依赖其 AAR/源码仓库。
- 因此本模块不包含 QsMusic 的派生代码；如后续真要合入其源码（MIT 允许），必须在本文件与
  仓库根 `THIRD_PARTY_NOTICES` 中补充具体 commit、文件清单与版权行，并保留下列许可证全文。

MIT License 全文见同目录 [`LICENSES/QsMusic-MIT.txt`](LICENSES/QsMusic-MIT.txt)。
该文件中的版权行以 QsMusic 仓库 LICENSE 原文为准；本次未合入其源码，仅保留许可证文本与设计出处说明，
后续若真正移植代码，必须替换为原仓库版权行与年份并补充具体文件清单。
