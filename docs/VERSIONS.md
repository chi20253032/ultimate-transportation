# ULTIMATE TRANSPORTATION — 対応バージョン一覧

最終確認: 2026-11-19（追随アップデート。セッション12時点の内容に Bedrock/Horizon の追随結果を反映）

## Java Edition (Fabric)

| 項目 | 対応バージョン | 検証状態 |
|---|---|---|
| Minecraft | 1.21.11 | 専用サーバーでロード/初期化/コマンド/tick 検証済み。クライアントはヘッドレス（Xvfb+llvmpipe）でワールド内動作ほぼ全域を検証済み（描画・走行・連結・GUI・航空/水上・インフラ連動。詳細は `reports/TESTS.md`）。MOD バージョンは 0.1.0 |
| Fabric Loader | 0.19.3（0.19.x 系） | サーバー検証で使用 |
| Fabric API | 0.141.2+1.21.11 | サーバー検証で使用 |
| Java | 21（openjdk 21.0.13 でビルド/検証） | — |
| ビルド | Gradle 8.12.1（通常環境向け）/ `java/manual-build.sh`（手動パイプライン） | 手動パイプラインは JAR 生成まで検証済み。Gradle は開発VMでデーモン通信が成立せず未検証 |

※ Minecraft 最新安定版 26.3 は Java 25 必須のため対象外（経緯: `docs/RESEARCH.md`）。

## Bedrock Edition

| 項目 | 対応バージョン | 検証状態 |
|---|---|---|
| Minecraft Bedrock | min_engine_version 1.21.80 以上 | 静的検証のみ（実機未検証） |
| @minecraft/server | 2.0.0（安定版） | — |
| @minecraft/server-ui | 1.3.0（安定版） | — |
| パックバージョン | 0.3.0（BP/RP 共通、UUID は 0.2.0 から維持） | セッション10で拡充、2026-11-19 の追随アップデートで Java 版の最終状態（8車種・2鉄道路線・複数列車フリートシミュレーション・旅客案内）に合わせて更新 |
| 配布形式 | `.mcaddon`（ビヘイビアーパック+リソースパック） | 生成済み（追随アップデートで再生成: 16,833 bytes、12エントリ） |
| Realms | 安定APIのみ・server-admin/server-net 不使用で対応設計 | **実機検証は未実施（未検証）** |

## Horizon (Rust Edition)

| 項目 | 対応バージョン | 検証状態 |
|---|---|---|
| Horizon 本体 | github.com/horizon-rust/horizon（Java 26.3 の Rust 再実装） | 実機未検証（VMに本体なし） |
| mod_api | github.com/arismoko/horizon フォークで開発中・変更中 | アダプタは形状を模した雛形 |
| Rust | rustc/cargo 1.75.0 でビルド・テスト検証 | 単体テスト65件全合格（追随アップデート後） |
| クレート | ut-core / ut-render / ut-horizon-adapter（ワークスペース） | ビルド成功。MOD バージョンは 0.1.0（`horizon-mod.toml`、api = "0.2"）。追随アップデートで Java 最終状態（8車種・2路線・複数列車分離制御・接近/遅延表示）へ追随済み |

## 共通データ形式

| 形式 | バージョン |
|---|---|
| 車両定義 `common/vehicle-definitions.json` | `$schema: ut-vehicle-definitions/v1` |
| 路線データ `common/routes-example.json` | `$schema: ut-routes/v1` |
