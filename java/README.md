# ULTIMATE TRANSPORTATION — Java Edition (Fabric)

エンティティを一切使わない統合交通MOD。車両はサーバー側のデータオブジェクトとして管理され、クライアントが独自レンダラーで描画します。

## 対応バージョン

| 項目 | バージョン |
|---|---|
| Minecraft | 1.21.11（最後の1.21.x。最新安定版26.3はJava 25必須のため対象外。理由は ../docs/RESEARCH.md） |
| Fabric Loader | 0.19.x 以上 |
| Fabric API | 0.141.x+1.21.11 系 |
| Java | 21 |

## 導入手順

1. Fabric Loader（1.21.11用）をインストール。
2. Fabric API の jar を `mods/` に入れる。
3. 本MODの jar（`build/libs/ultimate-transportation-0.1.0.jar`）を `mods/` に入れる。
4. サーバー/シングルプレイを開始（クライアント・サーバー両対応）。

## ビルド手順

通常の開発環境では:

```
# Gradle 8.12+ が必要
gradle build
# 成果物: build/libs/ultimate-transportation-0.1.0.jar
```

開発VMでは Gradle デーモンとの通信が環境起因で確立できないため、Loom と等価な
手動パイプライン（javac + tiny-remapper）でもビルドできます。実際にこの方法で
JAR を生成・検証済みです（2026-11-18）:

```
bash manual-build.sh
# 成果物: build/libs/ultimate-transportation-0.1.0.jar（intermediary 変換済み本番 jar）
```

生成された jar は **Fabric 専用サーバー（MC 1.21.11 / Loader 0.19.3 / API 0.141.2）で
ロード・初期化・コマンド実行（`ut list` / `ut help`）・tick・正常停止まで検証済み**です
（2026-11-18、検証一式は `server-test/`、結果は `../reports/TESTS.md`）。
クライアントも **ヘッドレス（Xvfb + Mesa llvmpipe）で起動・両エントリポイント初期化・
初回画面の実描画まで検証済み**です（検証一式は `client-test/`、画面は `../screenshots/client-title.png`）。
ただし**ワールド内での描画・操作画面・実走行は未検証**です。

## 使い方

- `/ut help` — コマンド一覧と運転キーの説明
- `/ut spawn <definition>` — 車両をデータオブジェクトとして生成（例: `/ut spawn ut:commuter_train_front`、`/ut spawn ut:city_car`）
- `/ut list` — 全車両の一覧
- `/ut couple` — 近くの連結可能車両（鉄道）を編成化
- `/ut board` — 最寄りの車両に乗車（運転席）
- 運転: W=加速 / S=ブレーキ / A・D=ステアリング（道路車両）、G=操作画面（速度・位置・ドア・ライト等）
- `/ut stop` — 停車、`/ut leave` — 降車、`/ut remove <uuid>` — 車両削除

## 既知の制限

- 描画はカラーボックスによるパーツ表現（高品質テクスチャモデルではない）。
- 同期は2tickごとの全量スナップショット（差分同期は未実装）。
- 航空・水上シミュレーション（離陸・失速・着陸 / 喫水・波・トリム）は Rust コアから移植した `FlightModel` / `MarineModel` をサーバー tick に接続済み。ただしゲーム内挙動（実際に離陸・浮上するか）は未検証で、航空の昇降入力は専用チャンネルが無いため運転者のスロットルで代用している。
- 信号・発車案内板はデータ/ロジック層（`dev.ut.infra` パッケージ: 閉塞・信号現示・発車時刻計算、駅モデル）を実装済み。ワールド内ブロックとの連動描画は未実装。
- Minecraft 26.3 対応には Java 25 + マッピング移行が必要。
