# 公開前チェックリスト & バージョン提案

状態凡例: ✅ 済 / ⬜ 未（ユーザーの判断・作業が必要） / 🔶 ドラフト用意済み（最終確認待ち）
このチェックリストは「準備」までです。実際の公開（アカウント作成・アップロード・公開ボタン）はユーザーが行います。

## バージョン提案

**提案: Java 版の初回公開バージョンを `1.0.0` とし、Modrinth / CurseForge ではリリース種別を Beta（ベータ）として公開する。**

**決定（2026-11-22、ユーザー）: 提案どおり `1.0.0` + Beta で初回公開する。`mod_version=1.0.0` への変更と JAR の再ビルドを実施済み。**

理由:

- 機能面はセッション1〜5で一通りの完成形（車両11種、鉄道/道路インフラ、自動運転、スマホ、ナビ、収納、描画拡張）まで揃い、「0.1.0」のままでは実態より過小に見える
- 一方で CEF 実描画・RT 実機など「環境依存の未検証」が残るため、正式版（Stable）を名乗るのは正直さに欠ける。バージョンは 1.0.0 に上げつつ、チャンネルを Beta にすることで両立させる
- 変更に必要な作業: `java/gradle.properties` の `mod_version=1.0.0`（✅ 2026-11-22 実施済み。JAR は `ultimate-transportation-1.0.0.jar` として再ビルドし、専用サーバー回帰も通過）

Bedrock パック（0.5.1）と Horizon 版（0.1.0）は従来どおり独立採番を維持し、今回の初回公開の主役は Java 版とする（Bedrock は実機未検証、Horizon はソース＋単体アプリ zip のため）。

## カテゴリ / タグ提案

- Modrinth: カテゴリ = Transportation、Technology、Adventure / ローダー = Fabric / 環境 = Client and server
- タグ候補: vehicles, trains, transport, automation, fabric, japanese（日本語対応を明記する場合）
- CurseForge: カテゴリ = Transport / Tech、対応バージョン 1.21.11 を正しく設定

## チェックリスト

### ドキュメント
- ✅ トップレベル `README.md`（日本語＋英語要約、検証済み/未検証を分離して記載）
- ✅ `docs/MANUAL.md` にセッション4の追記とセッション5（編集中）の節を追加。セッション3の Rinku 節には supersede 注記を挿入
- ✅ `CHANGELOG.md`（セッション単位のユーザー向け履歴）
- 🔶 ストア説明文ドラフト: `modrinth-description.md` / `curseforge-description.md`（バージョン表記の差し替えと最終確認待ち）
- ✅ 既知の問題リスト: `known-issues.md`
- ✅ セッション5の各チーム報告（`reports/session5-*.md`）が出揃い、統合検証（2026-11-22）を経て README / MANUAL / CHANGELOG の「編集中」表記を確定内容に置き換えた

### ライセンス / 帰属
- ✅ 本体ライセンス: MIT（`java/LICENSE`、Copyright 2026 ULTIMATE TRANSPORTATION project）。`fabric.mod.json` の `license: MIT` と一致。JAR 内にも `LICENSE_ultimate-transportation` として同梱される
- ⬜ **ルートに `LICENSE` が無い** → GitHub でライセンス認識させるため、`java/LICENSE` をリポジトリルートへコピーする（公開直前の作業としてユーザー/統合側で実施）
- ⬜ `bedrock/` と `horizon/` にライセンスファイルが無い → ソース公開時は各ディレクトリへ MIT のコピーを配置推奨
- ⬜ Horizon のソース zip（`ultimate-transportation-horizon-rust.zip`）と Bedrock の `.mcaddon` の中にもライセンスが入っていない → 再パッケージ時に同梱推奨
- 🔶 サードパーティ帰属: JAR 内 `THIRD-PARTY-NOTICES.txt` に @react-facet（MIT）、React（MIT）、AMD FidelityFX FSR 1（MIT、シェーダヘッダにも原文収録）、jcefmaven（Apache-2.0）、JCEF（BSD 3-clause）、JOGL/GlueGen（BSD）、Apache Commons Compress（Apache-2.0）を収録済み
- ⬜ **帰属の不足1件**: nested jar の **LWJGL Vulkan バインディング（BSD 3-clause）** が THIRD-PARTY-NOTICES.txt に未記載 → 公開前に追記が必要（ファイルは Mod リソース側にあるため、修正は統合側の作業）
- ⬜ セッション5で Rinku / MCEF が再び実行時依存になる場合、それらは同梱物ではないため帰属義務は生じないが、README の「任意依存」表記とバージョン指定（Rinku 3.0.4 / MC 1.21.11 等）の最終確認が必要

### 成果物
- ✅ セッション4最終 JAR の内容検査済み（開発残留物なし。詳細は `source-release-cleanliness.md`）
- ⬜ セッション5統合後の最終 JAR で、再度内容検査と MD5 記録を行う
- ⬜ バージョン番号の確定と `mod_version` への反映（上記「バージョン提案」）
- ⬜ （任意）`dev/ut/client/rt/RtSelfTest.class` を公開 JAR に残すか外すか判断

### スクリーンショット（ストアページ用候補）
既存の検証スクリーンショットから選抜するのが原則（新規の演出撮影は紹介映像チームと調整）。

- メイン: `screenshots/cars-01-scene.png`（タクシー外観）/ `~/workspace/ut-session4-shots/after/s4-after-02-citycar-enh-fsr.png`（拡張描画＋FSR 有効時）
- 比較: `~/workspace/ut-session4-shots/before/s4-before-01-citycar.png` と `after/s4-after-01-citycar.png`（フォトリアル化の前後）
- 機能: `after/s4-after-09-chest.png` と `s4-after-10-chest-item.png`（車両収納）、`after/s4-after-06-phone.png`（スマホ6タブ）
- 共存: `screenshots/integ-10-sodium-world.png`（Sodium 共存時の車両描画、セッション3統合時）
- 鉄道/駅まわりは `screenshots/` 内のセッション13〜21撮影分から、発車ボードと駅構造物が写っているものを選抜（1,495ファイルあるため公開前に目視選抜が必要）
- ⬜ 実機（RTX 環境）での撮影は未実施。RT のスクリーンショットをストアに載せる場合は実機確認後に差し替えること（現状の検証環境では RT 実描画が撮れない）

### 公開手順（ユーザーの作業）
- ⬜ Modrinth / CurseForge のアカウント作成とプロジェクト作成（ユーザー本人が実施）
- ⬜ GitHub リポジトリの作成と App 連携（従来からユーザー待ちのまま。リポジトリ名は `nova-os` とは別に `ultimate-transportation`）
- ⬜ 説明文ドラフトの貼り付け、カテゴリ/タグ設定、バージョン種別（Beta）の選択
- ⬜ 最終 JAR のアップロードと公開ボタン（ユーザー本人の最終判断）

## ユーザーに決めてほしいこと

1. バージョン: `1.0.0`（Beta チャンネル）案でよいか、`0.9.0` に留めるか
2. ライセンスは MIT で確定でよいか（既に `java/LICENSE` と `fabric.mod.json` は MIT で統一済み。変更するなら公開前が最後の機会）
3. 公開先の優先順位: Modrinth 先行か、CurseForge 同時か、GitHub のみ先行か
4. Bedrock 版（.mcaddon）と Horizon 版（ソース zip）を同じタイミングで出すか、Java 版のみ先行するか（どちらも実機未検証の注記付きになる）
5. 紹介映像（セッション5の映像チーム）が揃ってから公開するか、先に JAR だけ公開して映像は後追いにするか
