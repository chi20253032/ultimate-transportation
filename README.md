# ULTIMATE TRANSPORTATION

**エンティティを一切使わない、Minecraft 統合交通 Mod（Java Edition / Fabric）**

鉄道・道路・航空・水上を1つのシステムに統合した交通 Mod です。最大の特徴は **Minecraft のエンティティを完全に使わない** こと。車両はすべてサーバー側の「データ」として存在し、物理はカテゴリごとに専用ロジックで計算、描画はクライアントの独自レンダラーが行います。バニラの乗り物エンティティ、装甲立て、表示エンティティといった代替手段も一切使いません。

> 状態: Java 版 1.0.0 (Beta) 初回公開準備中。検証済み範囲と未検証項目は正直に分けて記載しています（下記「既知の制限」）。

---

## 特徴

- **車両11種**: 通勤電車（先頭車/中間車・連結対応）、新幹線、路面電車、リニア新幹線（設計最高速度 500 km/h）、自動車、タクシー、バス、貨物トラック、小型飛行機、フェリー
- **鉄道インフラ**: 信号（閉塞制御）、駅の発車ボード（実車両連動・遅延表示）、複数列車の同時自動運転（退避・譲り）、駅構造物の自動建築とホームドア連動
- **道路システム**: 道路/駐車・充電ブロック、EV バッテリーと充電、車両キーと施錠、駐車アシスト
- **自動運転**: 車は目的地（構造物・座標・駐車スポット）まで経路計算して自動走行。タクシーは呼ぶ→行き先選択→発進、降車後は自動で帰還
- **スマートフォン**: タクシー配車、車両管理（呼び寄せ/施錠/収納）、お知らせ、プレイヤー間メッセージ、ブラウザ（Web 版＋テキストブラウザ）、管理アプリ
- **カーナビ**: 目的地選択、経路案内（旋回予告・実測速度ベースの到着予測・お気に入り/履歴）
- **車内収納（チェスト）**: 乗車中に C キーで開く27スロットの車両専用ストレージ。スマホからも開けます
- **描画まわり**: 部位別マテリアルによる車両表現、FSR 1 アップスケーリング（本物）、独自フレーム生成（カメラ再投影方式）、Vulkan レイトレーシング経路（対応 GPU 向け、検出とフォールバック実装済み）
- **困ったときの救済**: 埋まった車両の自動復旧（最終手段はテレポート）、自動運転テレポートモード（`/ut tpmode`、既定 OFF）
- **サウンド**: カテゴリ別の走行音、ドア音、発車/到着チャイム（すべて自作音源）
- **OreUI 風 UI**（任意・既定 OFF）と **Web UI**（HTML/CSS/JS によるスマホ・ナビ画面。通常 UI への自動フォールバック付き）

姉妹実装として **Bedrock 版**（ビヘイビア/リソースパック＋Script API、パック 0.4.0）と **Horizon 版**（Rust、ソースのみ配布）もあります。どちらも Java 版の機能移植を進めていますが、実機動作は未検証です（下記「既知の制限」）。

> **改善セッション5（2026-11-22 完了）**: Web UI のデフォルトバックエンドを Rinku に戻し（内蔵 JCEF エンジンは Rinku/MCEF が無い環境で `/utweb builtin` を実行したときのみ起動）、元祖 MCEF にも対応。カーナビのレイアウトバグ12件を修正。スマホに SNS を実装（投稿・いいね・削除、履歴上限なし）。車両にテクスチャ描画経路を追加（全11車種、拡張描画 ON 時）。設定を GUI メイン化（`/utsettings`）。影 Mod（Iris）互換（共存確認済み、シェーダーパック使用時は FSR/フレーム生成/RT が自動で待機）。OreUI の適用範囲を拡大。Bedrock パックは 0.5.0（タクシー追加で全11車種、SNS 等を反映）、Rust 版は cargo test 119件合格。詳細は `reports/session5-*.md`。

## 動作環境（Java 版）

| 項目 | 要件 |
|---|---|
| Minecraft | **1.21.11** |
| Fabric Loader | 0.19.0 以上（0.19.3 で検証） |
| Fabric API | 0.141.2+1.21.11（検証で使用） |
| Java | 21 |

任意:

- **Web UI**: セッション5で **Rinku をデフォルト**に戻しました。優先順位は Rinku → MCEF → 内蔵エンジンで、内蔵 JCEF エンジン（初回のみ約150MBをダウンロード）は Rinku/MCEF がどちらも無い環境で `/utweb builtin` を実行したときだけ起動します。状態確認は `/utweb status`。どのバックエンドも使えない環境では通常（バニラ）UI に自動で切り替わります。
- **Sodium**: 0.8.14（MC 1.21.11）との共存・描画を確認済み。
- **Iris（影 Mod）**: セッション5で互換対応。Iris 1.10.8 + Sodium 0.8.14 との共存（起動・ワールド参加）を確認済み。シェーダーパック使用中は UT 側の FSR/フレーム生成/RT が自動で待機し、パックを切ると自動で復帰します（保存値は変更されません）。
- 実験的ビルド: Minecraft 26.3 向け JAR（`ultimate-transportation-0.1.0-mc26.3.jar`）もありますが、専用サーバー起動までしか確認できておらず、クライアントでの動作は未検証です。常用は 1.21.11 版を推奨します。

## インストール

1. Fabric Loader（1.21.11 用）と Fabric API を導入します。
2. 本 Mod の JAR を `mods/` フォルダに入れます。
3. ゲームを起動し、ワールドに入ります（シングルプレイ/専用サーバー両対応）。
4. Web UI を使う場合、初回だけエンジンのダウンロード（約150MB）が走ります。終わるまでは通常 UI が表示されます。

## 基本的な使い方

- 車両を出す: `/ut spawn city_car`（`ut:` 付きでも可）。一覧は `/ut list`
- 乗る: 車両を右クリック（1回目でドア、2回目で座席）または `/ut board`。降りる: **V** キー
- スマホ: `/ut phone` で受け取り、手に持って右クリック。タクシー配車・車両管理・メッセージ等
- タクシー: スマホで呼ぶ→到着したら乗る→スマホで行き先を選ぶ→**H** キー0.5秒長押しで発進
- カーナビ: 道路車両の運転席で **N** キー
- 車内収納: 乗車中または車両の近くで **C** キー

### キー操作（乗車中・既定値、設定で変更可能）

| キー | 動作 |
|---|---|
| W / A / S / D | 加速 / 左旋回 / ブレーキ / 右旋回 |
| G | 操作画面 |
| O | ドア開閉 |
| K | ライト |
| R | 車内で立つ/座る |
| X（0.5秒長押し） | 自動運転を停止 |
| V | 降車 |
| B | 駐車アシスト |
| H（0.5秒長押し） | タクシー発進 |
| N | カーナビ |
| U | 埋まった車両を復旧 |
| C | 車両の収納を開く |
| F7 | レイトレーシング切替 |
| F8 | ラスタ描画強化の切替 |
| F9 | FSR アップスケーリング切替 |
| F10 | UT フレーム生成切替 |

主要コマンド: `/ut help`、`/ut spawn`、`/ut list`、`/ut drive`（車の自動運転）、`/ut taxi`、`/ut infra`（鉄道インフラ）、`/ut remove`、`/ut admin`、`/ut tpmode`、`/utgfx`（描画設定）、`/utrt`（RT 状態）、`/utoreui`（OreUI 切替）。詳しい操作は `docs/MANUAL.md` を参照してください。

## 既知の制限（正直なリスト）

検証記録の詳細は `reports/TESTS.md` と `docs/LIMITATIONS.md` にあります。要点:

- **Web UI（CEF）の実描画は開発環境では未検証**です。開発 VM では CEF プロセスが起動できない環境制約があり、通常 UI へのフォールバック動作のみ確認済みです。実機での初回確認が別途必要です。
- **レイトレーシングの実描画は RTX 実機で未検証**です。対応 GPU の検出と、無い場合の通常描画へのフォールバックは確認済みです。DLSS は NVIDIA の非公開 SDK を同梱できないため未対応です。
- **FSR / フレーム生成の実 FPS・見た目は未検証**です（シェーダ単体とゲーム内有効化は確認済み）。フレーム生成は動く物体にゴーストが出ることがあります（方式上の限界）。
- **グラフィカルなマルチプレイの目視確認は未検証**です（同期はプロトコルレベルで実証済み）。
- リニアの 500 km/h は設計値です。開発環境での実測最高は 109.3 m/s でした（tick 性能の制約）。
- Bedrock 版は実機・Realms 未検証（ロジックテスト 203 件合格まで）。Horizon 版はソースのみで実機未検証、実クライアントへそのまま読み込む形ではありません。
- 手動運転の列車がホームで特定方向に進めない事象が1件未解決です（原因候補は記録済み）。自動運転列車の障害物停止は未実装です。
- 車内収納の「再起動後も中身が残る」点は実装済みですが、再起動サイクルでの実地確認は未実施です。

## ライセンス

MIT License（`java/LICENSE`）。サードパーティの帰属表示は JAR 内の `assets/ultimate_transportation/html/THIRD-PARTY-NOTICES.txt` にまとめています（@react-facet / React / AMD FidelityFX FSR 1 / jcefmaven / JCEF / JOGL・GlueGen / Apache Commons Compress 等）。

## ドキュメント

- 操作説明書: `docs/MANUAL.md`
- 既知の制限: `docs/LIMITATIONS.md`
- 変更履歴: `CHANGELOG.md`
- 公開準備（説明文ドラフト・チェックリスト）: `release-prep/`

---

## English summary

**ULTIMATE TRANSPORTATION** is a Minecraft (Java Edition / Fabric) transport mod that integrates rail, road, air and water vehicles — **without using a single game entity**. Vehicles exist purely as server-side data, physics is computed per category, and a custom client renderer draws them.

Features include 11 vehicle types (trains with consists, shinkansen, tram, maglev, cars, a taxi service, bus, truck, plane, ferry), railway infrastructure with block signalling and live departure boards, road autopilot with route planning, a smartphone (taxi dispatch, vehicle management, messaging, browser), car navigation, in-vehicle storage, FSR 1 upscaling, an original camera-reprojection frame-generation system, and an optional Vulkan ray-tracing path.

Requirements: Minecraft 1.21.11, Fabric Loader ≥ 0.19.0, Fabric API, Java 21. Sodium 0.8.14 coexistence is verified. Sibling Bedrock (0.4.0) and Rust/Horizon (source-only) implementations exist.

Honest limitations: CEF-based Web UI rendering and real-hardware ray tracing have not been verified on real hardware yet (graceful fallbacks are verified); the maglev's 500 km/h is a design figure; Bedrock/Horizon builds are unverified on real devices. See `docs/LIMITATIONS.md` for the full list. Licensed under MIT.
