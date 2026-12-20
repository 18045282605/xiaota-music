# Third-Party Notices

本套件参考并移植了以下 MIT 许可项目的协议实现思路与部分代码结构：

## QsMusic

- Repository: https://github.com/Qiersee/QsMusic
- Commit referenced: `c9828e63eadf8fc15061abde1df12350106e1f66` (2026-12-19)
- License: MIT
- Copyright (c) 2026 Qiersee
- Copyright (c) 2026 QsMusic contributors

移植范围：
- `NeteaseCrypto` 的 weapi/eapi/匿名用户名算法，`NeteaseSource` 的请求结构、匿名会话、二维码登录与取流参数；
- `KugouSource` 的签名 URL、complexsearch 参数、QR 登录两步接口、`KugouFiles` 多 hash 解析、`gateway.kugou.com/v5/url` 与 `priv_url` concept 取流、歌词接口；
- `QqSource` 的搜索接口与 tier 文件名/取流降级思路（并整合了云屿项目中已经实测过的两段文件名与 CDN 探测方式）。

MIT License 文本：

```
MIT License

Copyright (c) 2026 Qiersee
Copyright (c) 2026 QsMusic contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

本套件未拷入 QsMusic 第三方 UI/渲染组件（Glasmio、AndroidLiquidGlass 等），未引入 AGPL/GPL 代码。
