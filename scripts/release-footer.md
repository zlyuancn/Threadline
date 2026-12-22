---

安装包**未做代码签名**，首次运行会出现 SmartScreen「未知发布者」提示：
点「更多信息 → 仍要运行」即可。请先用 `SHA256SUMS.txt` 核对文件。

安装后主程序名为 `Threadline.exe`。数据目录为 `%PUBLIC%\Threadline`。

**Android 包**（`Threadline_<版本>_arm64.apk`，仅 arm64-v8a，Android 8.0+）：允许「安装未知来源应用」后安装；
用仓库内公开的签名密钥签名，只保证同包名版本可覆盖升级，**不是**来源防伪凭据——请核对 `SHA256SUMS.txt`。
旧版本机 debug 签名的测试包需先卸载。
