# ReveriePaint 镜像 + 更新检测

> **这不是 ReveriePaint 的官方仓库。** 这里只做两件事：把官方 Release 的原始 APK 搬过来（不改一个字节），以及提供一个用来检测更新的小工具。
> 官方源：[LanRhyme/ReveriePaint](https://github.com/LanRhyme/ReveriePaint) · 官网 [reveriepaint.lanrhyme.top](https://reveriepaint.lanrhyme.top)

---

## 为什么有这个仓库

官方下载页只给 GitHub 直链（海外线路），国内经常出现「没有合适的安装包」「下载失败」「一直转圈」，或者挑错了架构装不上。这里提供：

- **双通道直链**：豆包 CDN（国内快）+ 本仓库 GitHub Release
- **架构说明清楚**：不会再下错包
- **一个小软件**：自动识别架构、比对版本、一键下载安装

---

## 直接下载（当前 v1.12.2）

| 安装包 | 适用设备 | 大小 | 下载 |
| --- | --- | --- | --- |
| `ReveriePaint-v1.12.2-arm64-v8a.apk` | 2017 年之后绝大多数手机 / 平板（64 位） | 121.8 MB | [CDN 直链](https://aka.doubaocdn.com/s/LzebApIfFR) · [GitHub](https://github.com/uuuuuu105/ReveriePaint-Mirror/releases/download/v1.12.2/ReveriePaint-v1.12.2-arm64-v8a.apk) · [官方原链](https://github.com/LanRhyme/ReveriePaint/releases/download/v1.12.2/ReveriePaint-v1.12.2-arm64-v8a.apk) |
| `ReveriePaint-v1.12.2-armeabi-v7a.apk` | 32 位老设备、部分车机/平板 | 115.9 MB | [CDN 直链](https://aka.doubaocdn.com/s/Dm5gRl12oe) · [GitHub](https://github.com/uuuuuu105/ReveriePaint-Mirror/releases/download/v1.12.2/ReveriePaint-v1.12.2-armeabi-v7a.apk) · [官方原链](https://github.com/LanRhyme/ReveriePaint/releases/download/v1.12.2/ReveriePaint-v1.12.2-armeabi-v7a.apk) |

**完整性**：两个包与官方 Release 逐字节一致，sha256 见 [`version.json`](version.json)；签名仍是官方的 `CN=LanRhyme`，可以直接覆盖安装官方旧版。

**不知道自己该下哪个**：装好后随便用任意终端跑

```sh
adb shell getprop ro.product.cpu.abilist
# 输出里有 arm64-v8a → 下 64 位包；只有 armeabi-v7a → 下 32 位包
```

或者直接装下面的小软件，它会自己判断。

---

## 更新检测小软件：RP 更新检测 v1.0

只有 25 KB，没有任何第三方依赖，签名自签（`CN=RPUpdater`，与 ReveriePaint 无关，互不影响）。

| 版本 | 大小 | 下载 |
| --- | --- | --- |
| `RPUpdater-v1.0.apk` | 25 KB | [CDN 直链](https://aka.doubaocdn.com/s/3quSij0AxZ) · [GitHub](https://github.com/uuuuuu105/ReveriePaint-Mirror/releases/download/v1.12.2/RPUpdater-v1.0.apk) |

它做的事：

1. 读取本机 ABI，自动选 `arm64-v8a` / `armeabi-v7a`
2. 并发请求 `豆包 CDN / jsDelivr / GitHub raw / Pages / 镜像代理` 多个源拉取 [`version.json`](version.json)，取版本号最高的那份（CDN 缓存滞后也不影响判断），全挂再退到 GitHub Releases API
3. 读本机已安装的 `com.reverie.paint` 版本号，和仓库最新版做数值比对；同时单独问一次上游，镜像没跟上时直接提示
4. 点「下载并安装」走系统 DownloadManager，下完自动调起安装器

源码就在 [`updater/`](updater/)，`aapt2 + javac + d8 + apksigner` 手工编译，没有 Gradle，30 秒能重新出包。

---

## 更新源顺序

小工具并发请求下面 5 个源，解析成功后**取版本号最高的那份**，所以某个源被缓存拖旧也不会误判：

1. 豆包 CDN 快照 `https://aka.doubaocdn.com/s/AITW2q0bHA`（国内最稳，发布时的静态副本，兜底用）
2. `fastly.jsdelivr.net`（GitHub 内容 CDN）
3. `raw.githubusercontent.com`
4. GitHub Pages
5. `gh-proxy.com` 代理

全挂才退到 GitHub Releases API。换版时豆包快照要重新传一份，地址同步改 `updater/src/.../MainActivity.java` 里的 `VERSION_SOURCES[0]`。

## 网页版

<https://uuuuuu105.github.io/ReveriePaint-Mirror/>

打开就能看到最新版本、更新说明和两个架构的下载按钮，会根据浏览器提示的架构自动推荐一个。

---

## 数据格式：`version.json`

更新检测只认这个文件，字段如下（`urls` 按顺序尝试）：

```json
{
  "latest": "1.12.2",
  "versionCode": 78,
  "assets": {
    "arm64-v8a": {
      "name": "ReveriePaint-v1.12.2-arm64-v8a.apk",
      "size": 127744572,
      "sha256": "12977c...",
      "urls": ["https://aka.doubaocdn.com/s/xxxx", "https://github.com/..."]
    }
  }
}
```

上游发新版后，只要把两个 APK 传上来、改这里的 `latest` / `versionCode` / `sha256` / `urls`，小软件和网页就自动认新版本，不用重新发版。

---

## 同步上游

```sh
export GITHUB_TOKEN=你的token
python3 tools/sync_upstream.py
```

脚本会拉上游最新 release、下载两个 APK、算 sha256、重写 `version.json`，再提示你用 `gh release create` 上传。默认只更新文件，不会自动创建 release。

---

## 版权

ReveriePaint 由 [LanRhyme](https://github.com/LanRhyme) 开发，GPL-3.0。本仓库仅作分发镜像，不对软件做任何修改，也不提供任何担保。上游源码：<https://github.com/LanRhyme/ReveriePaint>。
