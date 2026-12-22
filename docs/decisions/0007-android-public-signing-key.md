# 0007 · Android 正式包用仓库内公开密钥签名，随 Release 发布 APK

- 日期：2026-12-22
- 状态：**已拍板**（用户选 A：「把密钥放进仓库（公开，不保密）」）
- 关联：`android/app/build.gradle.kts`、`.github/workflows/release.yml`、`scripts/release-footer.md`

## 决定

1. **Android 正式包使用仓库内公开的签名密钥**：`android/signing/threadline-release.keystore`
   （PKCS12、别名 `threadline`、口令 `threadline-release`），生成配置与密钥一并入库，CI 与本地构建
   都直接从仓库读取；不配置 GitHub Secrets，也不要求用户或维护者另存私钥。
2. **版本与桌面统一**：Android `versionName` 跟桌面 `package.json` 的版本一致，`versionCode` 每次发版递增；
   同一个 `vX.Y.Z` tag 的 Release 同时产出 Windows 安装包 / 便携包与 `Threadline_<版本>_arm64.apk`，
   APK 一并计入 `SHA256SUMS.txt`。
3. **安全边界写清楚**：这把密钥**不是秘密**，只用于满足 Android「同包名升级必须同签名」的要求；
   它不承担来源防伪或防篡改作用。README、CHANGELOG 与 Release 页脚都明确写出这一点，并提示用户
   只从本仓库 Releases 下载并核对校验和。

## 理由

1. 用户明确表示不可能长期保管私钥，也不想存放；方案 A 零保管负担，后续版本始终可覆盖升级。
2. 项目是公开 MIT 仓库、工具以 GitHub Releases 为唯一分发口，Android 包不是 Play 商店分发；
   签名在本场景的实际收益是「能升级」，而不是信任链。
3. 相比每次临时生成签名（新旧版本不能覆盖升级、必须卸载重装并迁配置）或要求用户提供持久化存储，
   公开固定密钥对使用体验最好。

## 代价与约束

- 拿到过这把密钥的人都能签出同包名、可覆盖安装的 APK；**切勿把它当作正品证明**，分发渠道只认 GitHub Releases。
- **密钥一旦启用不可更换、不可删除**：换密钥会让所有已装用户无法覆盖升级（只能卸载重装，本地数据需先导出配置迁移）。
  如果仓库历史被重写或密钥被删，Android 端将永久失去可升级路径。
- 早期本机 debug 签名的测试 APK（0.1.5 及之前，仅内部验证）与正式密钥不同，装正式包前须先卸载；
  正式包自 0.6.0 起可互相覆盖升级。
