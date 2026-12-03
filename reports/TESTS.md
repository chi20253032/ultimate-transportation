# ULTIMATE TRANSPORTATION — テスト結果 (PHASE 9)

実施日: 2026-11-18。**実際に実行した結果のみ**を記録する。実行できなかった項目は「未検証」と明記する。

## Horizon (Rust) — 実行済み ✅

`cargo test --workspace`（rustc 1.75.0）: **全14テスト合格、0失敗**

- ut-core (11): 数学（距離/補間、AABB交差）、物理（加速・移動、ブレーキで逆進しない、最高速度クランプ）、連結（トレイルサンプリング、距離不足時 None、連結オフセット）、路線（経路長・次駅）、世界（定義JSON読込+編成追従の統合テスト、保存/復元の往復）
- ut-render (2): LOD帯域、LODと状態（ドア/ライト）に応じたパーツ生成
- ut-horizon-adapter (1): モックホストでの tick による乗車者追従

`cargo build --workspace` も成功（テスト実行に伴いコンパイル完了）。

## Bedrock — 実行済み ✅（静的検証まで）

- `node --check` による `scripts/main.js` の構文チェック: **OK**
- 全 JSON ファイル（manifest×2、共通データ×2）のパース検証: **OK**
- `.mcaddon` 生成: **成功**（`ultimate-transportation.mcaddon`、12ファイル、zip 整合性は `unzip -l` で確認）

## エンティティ使用検査 — 実行済み ✅

grep 検査の結果、エンティティ生成・登録パターンの実コード一致は **0件**。詳細: `reports/ENTITY-AUDIT.md`。

## Java (Fabric) — ビルド未検証 ⚠️

- `gradle build` を4方式で試行したが、すべて **Gradleデーモンとの通信確立に失敗**（"Could not receive a message from the daemon"）。デーモン自体は起動・待機状態になることをログで確認したが、クライアントがグリーティングを受信できず、このVMの実行環境起因と判断。長時間の再試行は行わない方針に従い打ち切り。
- 代替の静的検証として `javac`（クラスパスなし）で全13ソースをパース: **構文エラー 0件**。出力された254件のエラーはすべて「パッケージが存在しない」「シンボルが見つからない」およびそれに起因する `@Override` 警告のみ（Minecraft/Fabric の jar が無いため当然の結果）。
- 結論: **Java版は「ソース完成・ビルド未検証」**。通常の開発PCでは `gradle build` でビルドできる構成（build.gradle / gradle.properties / fabric.mod.json は標準的な Fabric テンプレート準拠）。

---

# 継続セッション追記（2026-11-18 夜）— 実際に実行した結果のみ

## Java (Fabric) — ビルド成功 ✅（Gradleではない別方式）

Gradle は今回も複数方式を試したが全滅（下記「Gradle再挑戦の記録」）。代わりに **Loom等価の手動パイプライン**（`java/manual-build.sh`）で実JARの生成に成功した。

- 依存を直接取得: Minecraft 1.21.11 クライアントjar＋ライブラリ61本（piston-meta）、yarn 1.21.11+build.1、intermediary、fabric-loader 0.19.3、fabric-api 0.141.2+1.21.11、tiny-remapper 0.10.3。
- MC jar を official→intermediary→named にリマップ。fabric-api のモジュール jar 43本を intermediary→named にリマップ（配布api jarはintermediary形式であり、通常はLoomがこの変換を行う）。
- **javac コンパイル: 全16ソース（当初13＋継続セッションで追加した infra 3ファイル）エラー0件、22クラス生成**。その過程で、前セッションのソースが想定していた旧APIとの不整合を実APIに合わせて修正した:
  - `PersistentState.Type` 廃止 → Codec方式 `PersistentStateType` へ移行（`VehiclePersistentState` 書き換え）
  - NBTアクセサの Optional/デフォルト付き化、`putUuid/getUuid` 廃止 → `Uuids.INT_STREAM_CODEC` へ移行（`VehicleState`）
  - レンダリングAPI刷新: `WorldRenderEvents/WorldRenderContext` は `...rendering.v1.world` パッケージへ移動し、`commandQueue().submitCustom()` + `RenderLayers.debugQuads()` 方式へ書き換え（`VehicleRenderer`）
  - `Entity.getPos()` → `getEntityPos()`、`KeyBinding` カテゴリの `Category.create(Identifier)` 化、ラムダ捕捉の実効final違反1件を修正
- 本番 jar 生成: named→intermediary 変換＋`fabric.mod.json`（version展開済み・JSON妥当性確認）＋LICENSE を同梱。生成クラスが intermediary 名（class_4587 等）を参照していることを `strings` で確認。
- **再現性検証: 作業ディレクトリを新規にして `manual-build.sh` を通し実行 → EXIT=0、「javac OK: 22 classes」、JAR再生成を確認。**
- 成果物: `java/build/libs/ultimate-transportation-0.1.0.jar`（45,794 bytes、22クラス）。
- ただし **ゲーム内動作（起動・走行・描画）は引き続き未検証**。検証できたのはコンパイルとパッケージングまで。

### Gradle再挑戦の記録（全て失敗・打ち切り）

1. 新規 GRADLE_USER_HOME + `--no-daemon` + ヒープ縮小（-Xmx768m）→ 同症状で失敗。
2. 常駐デーモン + `--status`/再接続 → デーモンは登録されず停止扱い。
3. `--stacktrace` で真因を特定: クライアントがデーモン応答の読み取りで `IllegalArgumentException: Unexpected type tag 109`（='m'）— デーモンとは異なるバイト列を受信している。ループバック自体は Python/Java レベルの疎通確認では正常で、横取りでもない。
4. `setsid nohup` で完全分離したデーモン起動 → セッションを跨いで維持できず停止。
- 結論: このVMの実行環境では Gradle デーモン通信が成立しない。Gradleビルド自体は「未検証」のまま。代替の手動パイプラインで実JAR生成まで到達したため、Gradle方式の再試行は打ち切る。

## Horizon (Rust) — テスト拡充 ✅

`cargo test --workspace`: **全22件合格、0失敗**（前回14件 → +8件）
- 新規 `flight`（2件）: 離陸速度未満では離陸しない／離陸・上昇→失速・降下・着陸
- 新規 `marine`（3件）: 積載で喫水が深くなる／波の上下動は有界で速度とともに減衰／喫水深度への配置
- 新規 `signal`（3件）: 閉塞占有と信号現示（赤/黄/青）／発車時刻の繰り上がり計算／発車案内の「あと何分」

## Bedrock — 静的検証 ✅（実機は未検証のまま）

- 発車案内ロジック（路線データ `ROUTES`、`nextDepartures`、発車案内ボタン）を `scripts/main.js` に追加し `node --check` **OK**。
- `.mcaddon` を再生成（12エントリ、更新版 main.js 17,760 bytes の同梱を `unzip -l` とサイズ照合で確認）。

## エンティティ使用検査 — 再実施 ✅

新規コードを含む全ソースへ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（詳細は `reports/ENTITY-AUDIT.md`、生ログは `reports/ENTITY-AUDIT-raw.txt` を更新）。

## 未検証項目（正直な記録）

| 項目 | 状態 |
|---|---|
| Java版のゲーム内起動・走行・連結・GUI操作 | 未検証（JARは生成済みだが実機起動は未実施） |
| Java版の Gradle ビルド | 未検証（VM環境でデーモン通信が成立せず。代替の手動パイプラインでJAR生成済み） |
| Java版マルチプレイ同期 | セッション8でプロトコルレベル検証済み（ログイン・同期・入力駆動・2台同時接続）。グラフィカルクライアントでの目視確認は本環境のネットワーク権限により未実施 |
| Bedrock版の実機（PC/モバイル/コンソール）動作 | 未検証 |
| Bedrock版の Realms 動作 | **未検証**（安定APIのみ使用し制約は回避設計だが、実機確認なし） |
| Horizon 実機での MOD ロード・描画 | 未検証（Horizon 本体がVMに無い） |
| 長時間稼働・大量車両の負荷テスト | 未実施（全環境） |
| セーブ/ロードの実ゲームでの往復 | 未検証（Rustコアの単体テストでのみ往復確認済み） |
| スクリーンショット | 未取得（ゲーム内検証ができていないため。架空の画像は作らない） |

---

# 継続セッション3追記（2026-11-18 夜）— Java版 専用サーバー実機検証 ✅

## 検証方式

- 当初、fabric-installer CLI（方式1）と公式サーバーランチャーjar（方式2）を試したが、どちらも **Java の HTTPS 通信がこのVMのプロキシで成立せず失敗**（方式1: メタデータ取得時に例外 / 方式2: MCサーバーダウンロード時に `SSLException: Unsupported or unrecognized SSL message`）。長時間の再試行はせず、manual-build と同じ方針で curl 取得に切り替えた（方式3で成功）。
- 方式3: Fabric meta API のサーバー起動メタデータ（mainClass = `net.fabricmc.loader.impl.launch.knot.KnotServer`、ローダーライブラリ8本）を curl で取得。バニラサーバーjar（bundler形式）から内部サーバーjarとMCライブラリ39本を抽出し、クラスパス直指定で KnotServer をヘッドレス起動（`-Xmx1G -Xms512M`）。
- 環境: MC 1.21.11 / Fabric Loader 0.19.3 / Fabric API 0.141.2+1.21.11。mods フォルダに当MODのJAR＋fabric-api。flat ワールド、`online-mode=false`、view-distance=4。検証ドライバ: `java/server-test/run-server-test.py`（Done 検出後にコンソールコマンドを送り `stop` で正常停止）。生ログ: `java/server-test/server-test-run1.log` / `server-test-run2.log`。

## Run 1（従来JAR・新規ワールド）— 成功 ✅

- 起動約60秒で `Done (3.253s)!` 到達。ワールド新規生成完了。
- ロード済みMOD一覧に **`ultimate_transportation 0.1.0`** を確認。
- **`[UT] ULTIMATE TRANSPORTATION initialized (entity-free transport)`**（onInitialize: ペイロード登録・コマンドコールバック・ライフサイクルフック登録が例外なく実行）。
- **`[UT] Vehicle manager ready; 7 definitions loaded`**（SERVER_STARTED イベント＋PersistentState バインドが実サーバーで動作）。
- コンソールから `ut list` を2回実行 → フィードバック `Vehicles (data objects):` がログに出力され、**コマンド登録と実行を確認**。
- `stop` で全ディメンションのチャンク保存が完了し、**終了コード0**。
- tick ハンドラ（`VehicleManager.tick`）は車両0台・プレイヤー0人の条件で十数秒間エラーなく動作。

## Run 2（航空/水上モデル追加後の新JAR・既存ワールド再読込）— 成功 ✅

- 起動約30秒で `Done (0.632s)!`。既存ワールドの再読込も正常。
- 上記 Run 1 の確認項目（MODロード、[UT] 初期化、定義7件、`ut list`、正常停止・終了コード0）をすべて再確認。

## ログ中の ERROR について（いずれも MOD 起因ではない）

- `Yggdrasil Key Fetcher: Failed to request yggdrasil public key` — VM の Java-HTTPS プロキシ問題（上記方式1/2失敗と同根）。`online-mode=false` のため検証への実害なし。
- `No key layers in MapLike[{}]` — バニラの flat ワールド生成時のログ。
- **`dev.ut` を含む例外・スタックトレースは両 Run とも 0 件。**

## サーバー検証で確認できた範囲 / できない範囲

確認できた: MODロード、初期化処理、コマンド登録（`ut list` の実行）、PersistentState バインド、tick 経路、ワールド生成・保存・正常停止。
確認できない（引き続き未検証）: クライアント独自描画、操作画面GUI、運転入力、`/ut spawn`・`board`・`couple` の実動作（いずれもプレイヤー必須でコンソールからは実行不可。`ut spawn` はコンソールから送っても無言で no-op になることを確認）、マルチプレイ同期、航空/水上モデルのゲーム内挙動（実際に浮上・飛行させるにはプレイヤー操作が必要）。

## 実装拡充（同セッション）— Java へ航空/水上シミュレーションを接続 ✅（コンパイル＋サーバー起動まで）

- `dev.ut.vehicle.FlightModel` / `MarineModel` を新規追加。Rust ut-core の `flight.rs` / `marine.rs` の移植で、定数・意味論を一致させた（離陸速度=最高速度×0.30、失速=×0.25、最大上昇 12 m/s、失速降下 −6 m/s／喫水率 0.35→0.75、波振幅 0.15 m 等）。
- `VehicleState` に `airborne` / `verticalSpeed` を追加し NBT 保存/復元の対象にした。
- `VehicleManager.tick` に配線: air は overworld の heightmap で地面高を取得し FlightModel を適用（Java の入力ペイロードには昇降チャンネルが無いため、操縦者の throttle を elevator の代用とする適応を明記）。water は車両周辺の水面を走査（±数ブロック）し、見つかれば MarineModel を適用（荷重は乗車人数/座席数）。次元は現行設計どおり overworld 前提。
- `manual-build.sh` で再ビルド: **javac エラー0件、24クラス（従来22＋2）、JAR 再生成（48,817 bytes）**。上記 Run 2 でサーバー起動を再確認。
- なお同期ペイロードは従来から y 座標と pitch を含むため、垂直チャンネルの結果はそのままクライアントへ同期される設計（実クライアントでの目視は未検証）。

---

# 継続セッション4追記（2026-11-18 夜）— Java版 クライアント ヘッドレス検証 ✅（起動〜初回画面まで）

## 検証方式（方式1のみで到達。方式2は未使用）

- Xvfb（:99、1280x1024）+ Mesa llvmpipe ソフトウェアレンダリング（`LIBGL_ALWAYS_SOFTWARE=1` / `GALLIUM_DRIVER=llvmpipe`）で、Fabric クライアントを KnotClient 直起動（サーバー検証と同じ curl/meta 取得方針）。
- 構成: MC 1.21.11 クライアントjar + バニラライブラリ61本（manual-build のキャッシュ）+ loader-libs 8本。`run/mods` に当MODのJAR（`/ut help` 追加後の再ビルド品、24クラス、49,423 bytes）+ Fabric API 0.141.2。
- アセット: 公式 asset index 29 の**全4,593オブジェクト（443MB）をダウンロードし、全件サイズ照合OK**（`java/client-test/assets/`）。初回の Python 並列ダウンロードが途中でハングしたため、欠けた1,167件は curl（`--max-time` 付き）で補完した。
- セッション: オフライン引数（`--username UTClient --uuid 1111... --accessToken 0 --userType legacy`）。Microsoft 認証は行っていない（タイトル到達には不要だった。オンラインサーバーへの参加はこの方式では不可）。
- ドライバ: `java/client-test/run-client-test.py`、生ログ: `java/client-test/client-test.log`。

## 試行1（失敗・原因特定済み）

- クラスパスに `libs/*.jar` と書いたため Java のワイルドカード（`libs/*`）として展開されず、バニラ依存（jopt-simple / datafixerupper / brigadier）が欠落し `Failed to start Minecraft!`（`ClassNotFoundException: joptsimple.OptionSpec`）で終了（rc=1）。MOD起因ではない。
- `libs/*` に修正して再実行（同一方式内の修正であり、方式の変更ではない）。

## 試行2（成功）— 確認できたこと ✅

起動約36秒でタイトル到達マーカーを検出し、以下をログで確認した:

- `Loading 49 mods:` の一覧に **`ultimate_transportation 0.1.0`**。
- Render thread で **`[UT] ULTIMATE TRANSPORTATION initialized (entity-free transport)`**（メインエントリポイントがクライアント上でも初期化完了）。
- **`Setting user: UTClient`**、**`Backend library: LWJGL version 3.3.3-snapshot`**、テクスチャアトラス生成（`Created: 2048x2048x4 minecraft:textures/atlas/blocks.png-atlas` 他）。
- クライアントエントリポイント（`dev.ut.client.UltimateTransportationClient`: 同期レシーバ登録・レンダラー登録・キーバインド登録）は、起動が最後まで進み `dev.ut` 起因の例外・クラッシュレポートが **0件** であることから、ロード・実行されたと判断できる（エントリポイント自体に専用ログ行は無いため、この形の間接確認であることを明記する）。
- **スクリーンショット取得成功**: `screenshots/client-title.png`（143,518 bytes、プロジェクト直下 `screenshots/` に保存）。実際に描画された画面であることを目視確認した: **初回起動時のアクセシビリティ確認画面**（"Welcome to Minecraft!" / Narrator・Accessibility Settings・Language・Continue ボタン、背景はタイトル画面のパノラマ）。これはタイトルメニュー直前の初回画面であり、メインのタイトルメニューそのものではない（Continue を押せば進む画面）。

## ログ中の ERROR について（いずれも MOD 起因ではない）

- `Failed to fetch user properties` / `Yggdrasil Key Fetcher` — VM の Java-HTTPS プロキシ問題（サーバー検証時と同根）。オフライン起動のため到達への実害なし。
- `Failed to fetch Realms feature flags` — 同上。Realms は未使用。
- `Error starting SoundSystem. Turning off sounds & music` — VM にオーディオデバイスが無いため。サウンド無しで起動継続（ヘッドレス環境の想定内）。

## 確認できた範囲 / できない範囲

確認できた: クライアントでの MOD ロード、メイン+クライアント両エントリポイントの初期化、レンダリング初期化（LWJGL/アトラス生成）、初回画面の実描画。
**引き続き未検証**: ワールド内での車両描画（VehicleRenderer の実描画）、操作画面GUIの表示、`/ut spawn`/`board`/`couple` の実操作、運転入力、マルチプレイ同期、航空/水上のゲーム内挙動。これらにはワールドへの参加操作（画面クリック等）が必要で、今回のヘッドレス範囲外。

## サーバー再検証（Run 3）— `/ut help` 追加後 ✅

- `UtCommands` に `/ut help` を追加し `manual-build.sh` で再ビルド（javac エラー0件、24クラス、JAR 49,423 bytes）。
- 専用サーバードライバ派生版（`java/server-test/run-server-test3.py`、生ログ `server-test-run3.log`）で再確認: MODロード、`[UT]` 初期化、定義7件、`ut list` ×2、**`ut help` のヘルプ全文が出力されること**、正常停止（rc=0）、`dev.ut` 起因の例外0件。

## Rust 再確認 ✅

`cargo test --workspace` を再実行: **全22件合格、0失敗**（ut-core 19 + ut-horizon-adapter 1 + ut-render 2）。

## Bedrock 再確認 ✅（静的検証のみ）

`node --check` OK、`.mcaddon` の同梱内容（12ファイル）を `unzip -l` で再確認。実機/Realms は引き続き未検証。

## エンティティ使用検査 — 再実施 ✅

`/ut help` 追加分と検証ドライバを含む全ソースへ grep 再検査: 実コード一致 **0件**（詳細は `reports/ENTITY-AUDIT.md`、生ログは `reports/ENTITY-AUDIT-raw.txt` を更新）。

---

# 継続セッション5追記（2026-11-18 夜）— Java版 ワールド内検証 ✅（方式1で到達）

セッション4までの最大の未検証事項だった「ワールド内での車両描画・spawn/board/couple 実操作・GUI・走行」を、実クライアント上で検証した。**方式は1つだけ使用**（方式2は未使用）: セッション4のヘッドレス基盤（Xvfb :99 + Mesa llvmpipe + KnotClient 直起動 + オフライン引数）に **xdotool の合成入力**（`apt-get install -y xdotool` で導入）を追加し、画面遷移とコマンド入力を自動化した。ランチャ: `java/client-test/start-world-client.sh`、セッション全体のクライアントログ: `java/client-test/world-session5.log`。クライアントのメモリ配分は従来どおり `-Xmx1G`。

## options.txt の事前配置（自動化補助。いずれも検証対象そのものではない）

`java/client-test/run/options.txt` を以下のとおり変更した: `onboardAccessibility:false`（初回アクセシビリティ確認画面をスキップしタイトルメニューへ直接遷移）、`tutorialStep:none`、`renderDistance:6` / `simulationDistance:6`（負荷軽減）、`maxFps:30`、`pauseOnLostFocus:false`、`enableVsync:false`。

## 到達した画面遷移（すべてスクリーンショットで確認）

1. タイトルメニュー到達（`screenshots/world-01-title.png`。「Minecraft 1.21.11/Fabric (Modded)」表示、MODロード済み）。
2. Singleplayer → ワールドが無いため作成画面へ直接遷移（`world-02-select-world.png` は遷移中の「Preparing for world creation...」画面、`world-02-create-world.png` が作成画面）。Game Mode を Survival→Hardcore→**Creative** に切替、**Allow Commands: ON** にして「Create New World」。
3. 統合サーバー起動・ワールド生成・**プレイヤー参加**（ログ: `UTClient joined the game`、参加と同時に `[UT] Vehicle manager ready; 7 definitions loaded`）。参加直後の画面: `world-03-in-world.png`。
4. テスト用に `/fill` で石の平坦プラットフォーム（33×33）を作成し、`/time set day` と `/tp` で向き（南向き）を統一（`world-04-platform.png`、fill 成功のチャット表示付き）。

## ワールド内で確認できたこと ✅（画面 + ログの両方で確認）

- **車両の生成と独自描画**: `/ut spawn city_car` → チャットに `Spawned ut:city_car as data object 6c80415b-... (no entity created)`。プレイヤーの3m前方に **青い車体ボックス（レンダラーの車体色 0x3A6EA5）+ 黒い車輪ボックス** がワールド内に描画された（`world-05-spawn-city-car.png` が至近距離、`world-06-city-car-view.png` が数m離れた全景）。これはバニラのブロック/エンティティには存在しない形状であり、`VehicleRenderer` の実描画であることを目視確認した。
- **`/ut list` の実表示**: `Vehicles (data objects): - ut:city_car 6c80415b-... @ (-8.5, 68.0, 17.5) speed=0.0 m/s`（`world-07-ut-list.png`）。
- **乗車（board）**: `/ut board` → `Boarded (seat 0). Use the UT control screen or /ut stop.`、視点が運転席位置へ追従（`world-08-boarded.png`）。
- **走行（道路車両）**: 乗車中に W を3秒保持 → 車両がプラットフォームを離れて雪原の森まで移動。`/ut stop` 後に `/ut list` で **city_car の位置が z=17.5 → z=334.2（約317m移動）**、speed=0.0（停止）を確認（`world-09-driving.png`、`world-11-after-drive-list.png`）。
- **操作画面 GUI**: 乗車中に G キー → `VehicleControlScreen` が開き、ボタン6個（加速／減速／停止／ドア開閉／ライト／閉じる）が描画された（`world-10-control-screen.png`）。ボタン押下によるドア/ライトの状態変化そのものは今回未確認。
- **列車の生成と描画**: `/ut spawn commuter_train_front` / `commuter_train_car` で20m級の青い車体2両がプラットフォーム上に並んで描画された（`world-13-train-two-cars.png`。車輪・ドアパネル相当のパーツも視認できる）。
- **連結（couple）**: 2両の連結可能車両がある状態で `/ut couple` → `Formed consist fb9da0c6-... with 2 cars`（`world-15-coupled.png`）。なお連結対象が1両だけの状態では `Need at least 2 couplable vehicles nearby` のエラーになることも確認（`world-14-couple-list.png`）。
- **車両の削除**: `/ut remove <uuid>` → `Removed <uuid>` を2両分確認（同上 `world-14` のチャット履歴）。
- **セーブ/ロードの実ゲーム往復**: クライアントを終了し、同じワールドへ再参加したところ、車両2台（train_front / city_car）が **同一UUID・同一座標のまま復元** された（PersistentState の実クライアントでの往復を確認）。

## 検証過程で発見した不具合と修正（3件。いずれも修正後に再ビルド + サーバー回帰 + ワールド内で再検証）

### 不具合1: 長い車両（列車・フェリー等）で運転入力が一切送られない【修正済み】

- 現象: 単独の `commuter_train_front` に乗車して W を保持しても全く動かない（city_car は同じ手順で走行した）。
- 原因: クライアントの乗車判定が「車両中心から **5m以内**（`distSq < 25`、コメントには3mと記載）」の車両だけを対象にしていた。列車先頭車の運転席は中心から **8.6m**（新幹線11m、フェリー約10.6m）離れているため、乗車中でも入力送信条件を満たさなかった。G画面が列車で開かないのも同根。
- 修正: `UltimateTransportationClient` の乗車判定を「20m以内の最も近い車両」に変更（サーバー側は seat 0 の乗車者からの入力しか受理しないため、範囲拡大による誤作動はない）。
- 再検証: 修正版で train_front が **z=3.5 → 72.5（69m走行）** したことを `/ut list` で確認（`world-18-train-driving-fixed.png` は走行中の乗車視点）。

### 不具合2: 連結した編成が運転できない【修正済み】

- 現象: 不具合1の修正後も、連結した編成は W で動かなかった。連結すると両車が同一座標に重なって表示された（`world-16-consist-driving.png`、`world-17-consist-after-drive.png`）。
- 原因は2つ。(a) 入力の宛先: クライアントは「最も近い車両」宛に入力を送るが、運転席に座るプレイヤーに最も近いのは編成の**従属車（フォロワー）**であり、サーバーは「ペイロードが指す車両の seat 0 乗車者」しか受理しないため、入力が破棄されていた。(b) 座標の重なり: `Consist.sampleBehind` はトレイルが2点未満のとき先頭車の最新位置を返すため、先頭車が静止している間、従属車は先頭車と同位置に置かれる（設計上のフォールバックだが、見た目は重なる）。
- 修正: サーバー側の入力受信（`UltimateTransportation`）を、ペイロードの宛先ではなく **サーバー側の乗車状態** を正とし、乗車中の車両が編成メンバーなら **編成の先頭車へ入力を転送** するよう変更（`VehicleManager.consistHead` を追加）。ドア/ライトのトグルは乗車中の車両に適用。
- 再検証: 修正版で編成を走行させ、`/ut list` で **先頭車（commuter_train_car）z=187.8 / 従属車（commuter_train_front）z=167.0、間隔ちょうど20.8m = `Consist.offsetFor(1, 20.0)` = 車長20m + 連結間隔0.8m**、両車とも speed=1.5 m/s（惰行中）を確認。約47m惰行した後の再測定でも間隔20.8mを維持（z=235.4 / 214.5、speed=0.6 m/s）。**トレイル追従が実ゲームで設計どおりに機能することを確認した。**

### 不具合3: W を離してもスロットルが保持され続ける【修正済み】

- 現象: クライアントは入力が非ゼロのときだけペイロードを送るため、キーを離してもサーバー側の `throttle` が最後の値のまま残り、車両が加速し続けた（初期の走行テストで移動距離が想定より大きかった主因）。
- 修正: キー解放時に全ゼロのペイロードを1回送るよう `UltimateTransportationClient` を変更。
- 再検証: 上記の連結走行テストは修正版で実施し、キー解放後は惰行（drag のみ）になることを移動量と速度低下（1.5 → 0.6 m/s）から確認した。

### 修正の回帰確認

- 修正のたびに `java/manual-build.sh` で再ビルド（javac エラー0件、24クラス、最終JAR 49,636 bytes）し、`java/server-test/run-server-test3.py` の専用サーバーテストで MODロード・初期化・`ut list`・`ut help`・正常停止（rc=0）を再確認した（不具合1修正後と不具合2+3修正後の2回とも合格）。

## ワールド内検証でも未確認・残課題（正直な記録）

- **航空（small_plane の離陸）・水上（ferry の浮上）の実挙動は未検証**（今回の時間は鉄道・道路の検証と不具合修正に充てた。モデル自体はサーバー tick に接続済みで、ゲーム内での浮上・飛行の目視確認はまだ）。
- **G画面のボタン操作**（ドア開閉・ライト点灯の状態変化と描画反映）は未確認（画面が開くところまで）。
- **`/ut stop` の編成時の効き**: 連結走行後の `/ut stop` では、list 時点で speed=1.5 m/s が残っていた（乗車中の従属車にブレーキが適用され、先頭車の減速が緩やかだった可能性）。完全停止までの追跡は未実施。
- 道路車両・列車とも **地形への追従はしない**（spawn時のY座標を保持して直進する。森の中をそのまま突き進む挙動を目視で確認）。地形追従は今後の課題。
- 走行中の車両同士・ブロックとの衝突判定は未実装のため未検証。
- マルチプレイ（複数クライアント）同期は引き続き未検証（シングルプレイ統合サーバーでの検証のみ）。
- 検証の自動化は方式1（xdotool）のみで到達した。途中でコマンド文字列の先頭が欠けて通常チャットとして送信される事象が1回あり（`world-14` の `<UTClient> n commuter_train_front`）、対策としてスラッシュ入力後の待機とタイプ間隔を広げ、以後は発生しなかった。

## スクリーンショット一覧（`screenshots/`、全て実画面）

`world-01-title.png`（タイトルメニュー）/ `world-02-create-world.png`（ワールド作成: Creative + Commands ON）/ `world-03-in-world.png`（ワールド参加直後）/ `world-04-platform.png`（fill で作った試験プラットフォーム）/ `world-05-spawn-city-car.png`（spawn 直後の車体至近）/ `world-06-city-car-view.png`（city_car 全景）/ `world-07-ut-list.png`（/ut list 表示）/ `world-08-boarded.png`（乗車視点）/ `world-09-driving.png`（走行中）/ `world-10-control-screen.png`（G画面 GUI）/ `world-11-after-drive-list.png`（走行後の list: z=334.2）/ `world-12-train-front.png`（train_front spawn 時。車内にプレイヤーがいて車体は写っていない）/ `world-13-train-two-cars.png`（列車2両の並び）/ `world-14-couple-list.png`（remove 実行と couple のエラー表示）/ `world-15-coupled.png`（Formed consist 表示）/ `world-16-consist-driving.png` / `world-17-consist-after-drive.png`（不具合2の再現時: 両車同位置）/ `world-18-train-driving-fixed.png`（不具合1修正後の列車走行）

## エンティティ使用検査 — 再実施 ✅

セッション5で変更した3ファイルを含む全ソースへ grep 再検査: 実コード一致 **0件**（詳細は `reports/ENTITY-AUDIT.md` 再実施4、 生ログは `reports/ENTITY-AUDIT-raw.txt` を更新）。

---

# 継続セッション6（2026-11-18）: 航空・水上・G画面ボタンのワールド内検証＋不具合4件の修正、マルチプレイ接続の試行

セッション5の検証基盤（`java/client-test/start-world-client.sh` + xdotool 合成入力）を再利用し、同一ワールド「New World」で実施。検証支援スクリプト `java/client-test/drive6.sh`（コマンド送信をクライアントログの `[CHAT]` 行で検証する方式）を追加。なお本セッション中にVMが1回再起動され、クライアントプロセスと /tmp が消失したが、apt の os-intent 再生でツール類は復旧し、ワールドデータは無事だった。

## 試験場の追加構築

- 滑走路: 石ブロック帯 x −24..8 / y=67 / z 40..283、上空 y 68..80 を air でクリア（fill 4回、いずれも成功をログで確認）。
- 水上試験プール: x 24..72 / y 63..75 / z 40..88 を掘削（air 31,213ブロック）し、y 63..66 を水で充填（9,604ブロック = 49×4×49 の全量）。水面（最上位の水ブロック上面）は y=67。

## 航空検証（small_plane）— 不具合4を発見・修正後に離陸〜着陸の全行程を確認 ✅

### 不具合4: 全車種で最高速度が設計値に届かず、飛行機が離陸不能だった【修正済み】

- 切り分け（数値先行）: `VehicleState.step`（Java）/ `vehicle.rs`（Rust）の drag は `0.02×|v|×v` で、全開時の終端速度は √(加速度/0.02)。small_plane は √(2.5/0.02) ≈ **11.2 m/s** で頭打ちとなり、離陸速度 21 m/s（=0.30×maxSpeed 70）に原理的に到達できない。列車6.7 / フェリー5.0 / 自動車12.2 m/s も同様に設計最高速度（33.3 / 12 / 27.8）未満だった。セッション5の走行確認は低速域のみだったため顕在化しなかった。
- 実測（修正前ビルド）: 滑走路で全開25秒＋12秒走行後、`/ut list` で **(−8.5, 80.0, 542.1)、speed=11.1 m/s** — 予測どおりのプラトーで、y は地面ハイトマップへの追従のみ（離陸せず）。スクリーンショット `screenshots/air-01-runway.png`（滑走路）、`air-04-ground-roll.png` / `air-05-roll-late.png`（機体内部視点）。
- 修正: drag を **加速度×|v|×v / maxSpeed²** に較正し、全開終端速度 = maxSpeed になるよう変更（Java `VehicleState.step` と Rust `vehicle.rs` の両方）。Rust に回帰テスト `full_throttle_can_exceed_takeoff_speed` を追加（`cargo test --workspace` **23件全合格**、従来22件）。Java は再ビルド（JAR 49,643 bytes）＋専用サーバー回帰（run-server-test3.py、rc=0）合格。

### 不具合5: チャンク未ロード時に航空車両が y=−64 へ落下する【修正済み】

- 現象: セッション6再参加時の `/ut list` で、滑走路に駐機していた small_plane が **y=−64.0**（ワールド底）になっていた。原因: `FlightModel` は地上時に毎tickハイトマップへ吸着するが、車両チャンクが未ロードだとハイトマップが底値を返し、そのまま吸着していた。鉄道・道路は垂直モデルを持たないため無影響。
- 修正: `VehicleManager.applyVerticalModel` の先頭で、対象チャンクが FULL 状態で存在しない場合は垂直モデルを適用しないガードを追加。再ビルド（JAR 49,707 bytes）＋サーバー回帰合格。修正後の再参加では駐機機体は y=68.0 を維持（−64 への吸着は観測されず）。なお −64 の観測自体はワールド起動直後の一過性事象で、6b セーブ時点では自己復旧していた（地上時は毎tick再吸着するため）こともあわせて記録する。

### 離陸〜着陸の実測（修正後ビルド）

- 滑走路始端 (−8.5, 68, 47.5) から乗車・全開: 約16秒後に G画面で確認、直後の `/ut list`（12:21:54）で **(−8.5, 274.1, 850.6)、speed=50.0 m/s**。離陸速度21 m/s を大きく超え、高度は地面68 → **274.1**（+206m）。
- 視覚証拠: `screenshots/air-09-screen-closed.png` — コックピット視点で**雲海が眼下**に広がる（高度約274での飛行を目視確認）。`air-08-control-screen-flight.png` は飛行中の G画面（ボタン群。ステータステキストは不具合6のため未表示だった時点のもの）。
- スロットルを切った後はエレベーター0で水平滑空（y=275.0 一定、z=1,249 → 1,873、速度 40.8 → 29.7 m/s と緩減速）を観測し、最終的に **(−8.5, 77.0, 2092.8)、speed=0.0** で地形高度に着陸・停止したことを確認。**離陸・上昇・滑空・降下・着陸の全行程をゲーム内で確認した。**

## 水上検証（ferry）— 不具合7を発見・修正後に浮上・喫水・航行を確認 ✅

### 浮上と喫水（修正前ビルドでの初期確認）

- スポーン直後（無荷重）: **(48.5, 65.0, 61.5)**。予測 = 水面67 − 喫水2.1（荷重0: 0.35×船体高6.0）+ bob ±0.15 = 64.9±0.15 と一致。浮上モデル自体は設計どおり。
- 外観: `screenshots/water-02-ferry-floating.png`（プール水面に浮かぶ船体を岸から撮影）。

### 不具合7: 乗船するとフェリーが沈み、二度と浮上しなくなった【修正済み】

- 現象: 乗船後の `/ut list` で ferry が **y=60.6**（船体上面66.0 < 水面67 で**完全に水没**）。降船後も 60.6 のまま不変。外観でも船体が水面から消えた（`water-04-after-leave.png`）。
- 原因（2段）: (1) `sampleWaterSurface` の走査窓が車両の現在 y 基準の +2/−3 しかなく、正しい浮上位置が水面から喫水ぶん（>3m）下にある場合、窓の上端が水面より下になり、「窓内で最上位の水」を水面と誤認して毎tick 1段ずつ沈むラチェットが発生。最後は窓内に水が無くなりモデルが適用されず、水没したまま固定された。(2) 助長要因として、Java 組み込み定義の座席数が共通JSONとずれていた（ferry 2席 vs JSON 3席、ほか train_car 2 vs 3、shinkansen 2 vs 3、city_bus 3 vs 5）。ferry は荷重が 1/2 になり喫水 3.3m と深く、ラチェットの発動条件（喫水 > 約3m）を満たした。
- 修正: (a) 水面走査を **±24 の長い柱状走査（上から最初の水を水面とする）** に変更し、現在 y に依存しない方式にした。(b) Java 組み込み定義の座席リストを共通JSONに一致させた（train_car / shinkansen_front / city_bus / ferry）。
- 回帰確認（修正後ビルド）: 水没したまま保存されていた ferry が、再参加後に **y=65.0 へ自動復帰**（無荷重の正しい浮上位置）。乗船すると **y=64.2**（予測: 67 − 喫水2.9（荷重1/3） + bob ≈ 64.1±0.15）で安定し、ラチェットは再発しなかった。

### 航行の実測（修正後ビルド）

- W保持8秒で **z 61.5 → 86.7（25.2m 前進）、speed 3.7 m/s**、y は水面追従を維持（縁辺部では局所水面が1段低く y=63.2 — プール縁の水位差にモデルが正しく追従したもの）。`screenshots/water-05-ferry-sailing.png`（ブリッジ席からの航行中視点）。
- 観察事項: スロットルを切った後もフェリーは惰行してプールを出、地形を滑走して (48.5, 59.0, 152.6) で停止した。水上車両の座礁・陸上での停止処理は未実装で、既知の制限（車両は地形追従しない）の範囲として記録する。

## G画面ボタン検証 — ドア/ライトの状態変化を確認 ✅（あわせて不具合6を修正）

### 不具合6: G画面のステータステキストが表示されていなかった【修正済み】

- 現象: セッション5・6前半の G画面スクリーンショットで、ボタンは描画されるのにタイトル/車種/速度/位置/ドア・ライト状態のテキストが一切見えなかった。
- 原因: テキスト色に 24bit RGB（0xFFFFFF 等）を指定していた。1.21.11 の描画は ARGB 前提で、アルファ 0x00 = 完全透明になっていた。ボタンの文字は ButtonWidget 側の正しい色指定で描かれるため影響がなかった。
- 修正: 色を不透明 ARGB（0xFFFFFFFF / 0xFFE0E0E0 / 0xFFFF8080）に変更。

### ボタン操作の実測（修正後ビルド、city_car）

- G画面を開くと全ステータスが表示された: 車種 ut:city_car / 現在速度 0.0 m/s / 位置 (−8.5, 68.0, 47.5) / **ドア: 閉 / ライト: OFF**（`screenshots/gui-01-screen-initial.png`）。
- 「ドア開閉」ボタンを合成クリック → 状態表示が **ドア: 開** に変化（`gui-02-doors-open.png`）。
- 「ライト」ボタンを合成クリック → **ライト: ON** に変化（`gui-03-lights-on.png`）。
- 外観でも確認: 画面を閉じて車両前方から撮影すると、前面にライト点灯ボックス（淡黄色）が描かれ、両側面のドアパネルが後方へスライドした開状態で描かれた（`gui-04-exterior-lights-doors.png`）。
- **G画面ボタンによるサーバー側状態の変更→同期→画面表示→3D描画反映までの一連を確認した。**

## マルチプレイ同期 — 試行したが接続確立に至らず【未検証のまま】

- 方式: 専用サーバー（`java/server-test/`、Xmx768M、online-mode=false）＋ クライアント1台（Quick Play で 127.0.0.1:25565 へ接続）。検証支援 `java/server-test/run-mp-test.py`、`java/client-test/start-mp-client.sh` を追加。
- 結果: **2回試行し、いずれもログインのプロトコル遷移中にクライアント側が切断**した。クライアントの表示は「Failed to connect to the server / Internal Exception: io.netty.handler.codec.DecoderException: Pipeline has no inbound protocol configured...」、ログは「Connection closed during protocol change」。サーバー側ログには接続の痕跡自体が残らなかった（`screenshots/mp-01-connecting.png` / `mp-02-state.png`）。
- 切り分け済みの事実: (a) サーバーは 25565 で待ち受け、**ステータスプロトコルには正常応答**する（生プローブで `{"description":"UT server verification","version":{"name":"1.21.11","protocol":774}}` を確認）。(b) 1回目はサーバーの `pause-when-empty-seconds=60` の一時停止と接続が同時刻だったため、これを 0 に無効化して再試行したが結果は同一（= 原因ではなかった）。(c) 同一クライアント＋同一MODは統合サーバー（シングルプレイ）では正常に動作する。(d) 専用サーバーは手組みクラスパス（bundler 展開 jar）で、これまでコンソール操作のみでしか使われておらず、実クライアントのログインが成功した実績は本環境では無い。VM のネットワーク介入（Java TLS や Gradle デーモン通信の破損と同種）がログイン段階に影響した可能性も排除できない。
- GUI の Direct Connection からの接続も試みたが、合成クリックが「Direct Connection」ボタンで遷移せず（ホバー表示までは確認）、ログイン方式としては Quick Play と同一経路のため、これ以上の再試行は行わなかった。
- **結論: マルチプレイ同期は未検証。** 少なくとも「ステータス応答までの到達性」は確認済みだが、ログイン確立・車両同期の確認はできていない。

## セッション6の修正一覧と回帰

| 不具合 | 修正 | 回帰 |
|---|---|---|
| 4. drag 較正不良で離陸不能 | `VehicleState.step`（Java）/ `vehicle.rs`（Rust）の drag を maxSpeed 較正に変更 | Rust テスト23件全合格（新規回帰テスト追加）、Java 再ビルド＋サーバー回帰合格、ワールド内で離陸〜着陸を確認 |
| 5. 未ロードチャンクで航空車両が y=−64 へ吸着 | `applyVerticalModel` にチャンク存在ガード追加 | Java 再ビルド＋サーバー回帰合格、再参加で y=68 維持を確認 |
| 6. G画面テキストが透明色で不可視 | テキスト色を不透明 ARGB に変更 | ワールド内で全ステータス表示を確認 |
| 7. 水面走査ラチェットでフェリー水没＋座席定義の不整合 | 走査を ±24 柱状に変更、Java 組み込み座席を共通JSONに一致 | 水没フェリーの自動復帰・乗船時の喫水安定・航行をワールド内で確認 |

- 最終JAR: `java/build/libs/ultimate-transportation-0.1.0.jar` **49,722 bytes**（24クラス）。各修正のたびに `java/manual-build.sh` で再ビルドし、`run-server-test3.py` の専用サーバー回帰（MODロード・初期化・コマンド・正常停止 rc=0）を実施した。

## セッション6のスクリーンショット一覧（`screenshots/`、全て実画面）

`air-01-runway.png`（滑走路）/ `air-02-plane-spawned.png` / `air-04-ground-roll.png` / `air-05-roll-late.png`（修正前: 地上滑走のみ）/ `air-06-plateau-list.png`（修正前: 11.1 m/s プラトーの list）/ `air-08-control-screen-flight.png`（飛行中のG画面）/ `air-09-screen-closed.png`（高度274・雲海上のコックピット視点）/ `water-01-ferry-spawned.png` / `water-02-ferry-floating.png`（浮上外観）/ `water-03-riding-low.png` / `water-04-after-leave.png`（水没状態）/ `water-05-ferry-sailing.png`（航行中）/ `gui-01-screen-initial.png` / `gui-02-doors-open.png` / `gui-03-lights-on.png` / `gui-04-exterior-lights-doors.png`（G画面検証）/ `mp-01-connecting.png` / `mp-02-state.png`（接続失敗画面）/ `mp-03-server-list.png`〜`mp-06-direct3.png`（サーバーリスト画面）/ `session6c-current.png` / `session6d-current.png`（作業中の状態確認）

---

# 継続セッション7（2026-11-18）: モデル作り込み（鉄道車両の外装詳細化＋車内内装）

計画書 `docs/MODEL-ENRICHMENT-PLAN.md` に基づき、`VehicleRenderer` を全面改訂した。対象は鉄道車両（通勤電車・新幹線）に集中し、道路車両は車種別ボディ色とバスの行先表示のみの小変更に留めた。検証は従来基盤（manual-build → 専用サーバー回帰 Run 3 → Xvfb + xdotool のワールド内確認、同一ワールド「New World」の滑走路）を再利用。検証ドライバは `java/client-test/drive7.sh`（drive6.sh のログ参照先を変更）。

## 実装内容（すべて MOD 独自レンダリング、エンティティ不使用）

- **外装**: 車体をセグメント分割（下部パネル／帯／窓ガラス／窓上パネル／屋根帯）に変更。窓ガラスはアルファ付き頂点色で描画し、**半透明になることを実画面で確認**（車内が窓越しに透けて見える）。車体色＋帯のカラーリング（通勤=銀＋青帯、新幹線=白＋青帯）。台車＋車軸＋車輪（1両8輪）、屋根の空調箱、前面は前面窓（暗色ガラス）＋行先表示（黒箱＋アンバー帯で LED を表現）＋ヘッドライト、後面は貫通扉表現＋テールライト（ライト ON で増光）。パンタグラフは2段アーム＋接触帯のダイヤ型に作り替え、速度に応じてアーム角が変化（停車時 降下寄り／走行時 上昇）。新幹線には傾斜ノーズ（ピッチ付きボックス）を追加。
- **ドア**: 1両あたり4箇所（新幹線は長さから自動計算）の両開きドアを実開口部に配置し、クライアント側で開度を補間する**スライドアニメーション**を実装（約0.5秒で全開）。ドアパネルにも窓ガラスと帯を付け、壁側にはドア枠トリムとステップ板を追加。
- **内装**（LOD 0 のみ描画）: 床・天井＋照明帯、窓下／窓上の内壁ライナー（ドア開口部は欠けさせる）、通勤電車はロングシート（緑、端部は優先席色）＋つり革（レール＋ストラップ＋輪を2列）、新幹線は 2+2 クロスシート列（青＋白ヘッドレスト）＋荷棚、運転台は仕切り壁（中央に通路開口）＋コンソール＋傾斜計器パネル（計器風アクセント＋マスコンレバー）＋運転席。
- 汎用描画（道路・航空・水上）は従来形状のまま、車種別ボディ色とバスの行先表示箱のみ追加。

## 検証で発見した問題と修正（1件）

### 計器パネルが運転席視点を塞ぐ【修正済み】

- 現象: 初版では乗車直後の運転席視点の大部分が計器パネルの暗色で覆われた（`interior-01-driver.png` 相当の状態を再現し撮影）。
- 原因: 座席追従は毎 tick 座席座標へテレポートするが、実測ではプレイヤーの足元が車両原点の高さ（y=68.0、F3 で確認）に落ち着き、視点高は相対約1.62。計器パネル上端（相対1.78）が視点より高かった。
- 修正: コンソールは据え置き、計器パネルを相対1.30中心・高さ0.42に下げ、計器類とレバーも追随させた。再ビルド＋サーバー回帰合格後に再撮影し、前面窓が視界の中心になり、パネルは下方のダッシュボードとして見えることを確認（`interior-02-driver-fixed.png`）。

## ワールド内で確認できたこと ✅（画面で目視確認）

- **側面外観**: 銀色車体、半透明の窓帯（車内のベンチ・つり革が透けて見える）、青帯、ドアパネル、屋根上のパンタグラフ（`exterior-02-side.png`）。
- **前面外観**: 前面窓、行先表示のアンバー帯、帯の回り込み、ヘッドライト、スカート（`exterior-03-front.png`）。ライト ON 時は前面に発光グローが追加される（`exterior-09-front-lights.png`、G画面表示でも ライト: ON を確認）。
- **後面外観**: 貫通扉表現と赤いテールライト、屋根上のパンタグラフ（`exterior-04-rear.png`）。
- **ドア開状態**: G画面「ドア開閉」で開にし（G画面表示 ドア: 開 を確認）、外から見て全ドアのパネルが左右にスライドして開口部が開いていることを確認（`exterior-07-doors-open-side.png`、`interior-05-cabin.png` でも開いたドア越しに外が見える）。
- **客室**: ロングシート、内壁ライナー、窓、天井の照明帯、2列のつり革、床、奥の運転台仕切り（`interior-05-cabin.png`、車両後方から前方を撮影。`exterior-01-spawned.png` もスポーン直後に車内から撮影された客室）。
- **運転台**: 乗車（seat 0）視点で前面窓＋計器パネル＋マスコンレバーを確認（`interior-02-driver-fixed.png`）。仕切り壁と運転席背面は三人称視点でも確認（`interior-04-doors-open-status.png`、`interior-08-cab-during-drive.png`）。
- **走行**: 新ビルドで通勤電車が z=58.5 → 145.1（約87m）走行し `/ut stop` で停止（speed 0.0）したことを `/ut list` で確認。連結も再実施し「Formed consist ... with 2 cars」を確認（ただし連結直後の両車重なりはセッション5以来の既知挙動のままで、編成の分離走行ショットは取得できなかった。`exterior-05-consist-side.png` は重なった状態の側面）。
- **新幹線**: 白車体＋青帯＋前面窓＋行先表示＋傾斜ノーズの外観（`exterior-10-shinkansen-front.png`）。クロスシート列（青シート＋白ヘッドレスト、2+2 配列）は車内視点の撮影で確認（`interior-07-shinkansen-cabin.png`。スペクテイター視点のため屋根越しの見え方になっており、パンタグラフのダイヤ型フレームも同時に写っている）。
- **パンタグラフ近接**: アームの X/ダイヤ形状と接触帯を至近で確認（`exterior-11-pantograph-closeup.png`）。

## 未確認・残課題（正直な記録）

- ドアのスライド**途中**フレームは撮影できなかった（合成入力の反映遅延で、開操作の確定が数秒遅れたため）。アニメーション自体はクライアント側補間で実装し、閉状態（`exterior-02`）と開状態（`exterior-07`）の両端は実画面で確認済み。
- パンタグラフの「走行中の上昇」状態は、走行中の三人称カメラが車内に食い込んだため外観撮影できていない（停車時形状と速度連動のコードは確認済み。走行そのものは list で確認）。
- 編成（2両）の分離状態の外観ショットは未取得（連結直後の重なりは既知挙動）。
- 行先表示は文字ではなく色帯による表現（頂点色クアッドのみの描画方式のため）。側面行先表示は未実装。
- 新幹線の客室はスペクテイター視点での確認のみ（通常の乗車視点では座席背面が視界の大半を占める位置関係だった）。
- 道路車両（city_car / city_bus）の内装は未着手（外観の色分けとバス行先表示のみ）。時間が余ればの扱いだったが、本セッションは鉄道優先で終了。

## ビルド・回帰

- `java/manual-build.sh`: javac エラー0件、**25クラス**（従来24）、最終JAR **57,380 bytes**（従来49,722）。修正のたびに再ビルドし、`run-server-test3.py` の専用サーバー回帰（MODロード・初期化・定義7件・`ut list`/`ut help`・正常停止 rc=0）を実施（初版・修正版とも合格）。
- エンティティ監査を再実施: 実コード一致 **0件**（ENTITY-AUDIT.md 再実施6）。

## セッション7のスクリーンショット一覧（`screenshots/`、全て実画面）

`exterior-02-side.png`（側面・ドア閉）/ `exterior-03-front.png`（前面）/ `exterior-04-rear.png`（後面・テールライト）/ `exterior-05-consist-side.png`（連結直後の重なり状態）/ `exterior-07-doors-open-side.png`（側面・ドア開）/ `exterior-09-front-lights.png`（前面・ライトON）/ `exterior-10-shinkansen-front.png`（新幹線前面〜側面）/ `exterior-11-pantograph-closeup.png`（パンタグラフ近接）/ `interior-01-cabin-from-seat.png`（客席座席からの客室）/ `interior-02-driver-fixed.png`（運転席視点・修正後）/ `interior-04-doors-open-status.png`（三人称: 仕切り・運転席背面・開いたドア）/ `interior-05-cabin.png`（客室全景）/ `interior-06-status2.png`（G画面: ドア開・ライトON表示）/ `interior-07-shinkansen-cabin.png`（新幹線クロスシート列）/ `interior-08-cab-during-drive.png`（走行中の三人称・車内）ほか、タイトル〜参加までの遷移 `exterior-00*.png`、検証途中の `interior-01b-f3.png` / `interior-03-control-screen.png` / `interior-03b-gscreen-attempt.png`。

## セッション6終了時点の未確認・残課題

- **マルチプレイ同期は未検証**（上記のとおり接続確立に至らず）。
- 編成時の `/ut stop` の完全停止までの追跡は未実施（セッション5からの継続課題）。
- 車両の地形追従なし、衝突判定なし、水上車両の座礁処理なし（既知の制限）。
- G画面の「スロットル」行がボタンと一部重なって表示される（軽微なレイアウト問題を gui-01 で観察）。
- 検証ハーネスの注意点: コマンド送信リトライがスポーン系コマンドを二重実行することがある（フィードバック遅延時）。これは検証基盤側の事象で、MOD の不具合ではない。

---

# 継続セッション8（2026-11-18）: マルチプレイ同期の検証 — 根本原因の特定とプロトコルレベルでの実証

## セッション6の失敗の根本原因を特定【環境要因・MODの不具合ではない】

- Java の生ソケットで 127.0.0.1:25565 へ接続する最小プログラム（/tmp/JDump.java）を実行したところ、サーバー応答の代わりに、接続の先頭バイトとして平文テキスト `muse: Other TCP connections is turned off for this assistant. To allow it, ask the user to open Muse settings -> Permissions -> Direct network protocols and swi…`（193バイト、直後に接続リセット）が返ってきた。
- つまり **このエージェント実行環境では、Java プロセスからの直接 TCP 接続が Muse ランタイムのネットワーク権限レイヤーに横取りされ、平文の拒否メッセージが注入されて切断される**（「Direct network protocols」権限が OFF）。先頭バイトは 0x6D（'m'）= **109** で、セッション1〜2で Gradle デーモン通信を壊した「Unexpected type tag 109」と完全一致する。
- この単一の原因で、これまでの環境系の失敗がすべて説明できる: Gradle デーモン通信の破損、Java からの HTTPS 失敗（TLS の ClientHello に平文が返る＝「Unsupported or unrecognized SSL message」）、セッション6の Minecraft クライアントのログイン失敗（クライアントが Minecraft パケットの代わりに `muse:…` 平文を受信 → DecoderException「Pipeline has no inbound protocol configured」。サーバー側に接続痕跡が残らなかったのも当然）。
- Python プロセスの TCP 接続は横取りされない（本セッションのプローブで実証）。専用サーバーは待ち受け専用のため影響を受けなかった。シングルプレイは統合サーバーがインプロセス通信のため影響を受けなかった。
- **エージェント側でこの権限レイヤーを迂回する手段（中継等）は行わない。** グラフィカルな実クライアントでマルチプレイを試すには、ユーザーが Muse 設定 → Permissions で「Direct network protocols」を有効化する必要がある。

## 方式1: 公式ランチャー構成のサーバー【環境要因で不成立】

- `java/server-test-official/` に fabric-server-launch.jar + server.jar + maven 形式 libraries/（47 jar、bundler 展開ツリー含む）を組み立て、ゲーム jar 名の指定（`-Dfabric.installer.server.gameJar`）まで進めたが、インストーラが初回セットアップで meta.fabricmc.net への Java HTTPS 接続を試み、上記の横取りで失敗。2回の試行で同一結果。**この環境では公式ランチャー経路も不成立**と記録する。

## 方式2: プロトコルレベルクライアント（Python 実装）による検証【成立】

検証支援: `java/server-test/pyprobe2.py`（Minecraft プロトコル 774 / MC 1.21.11 のログイン〜設定〜プレイ状態を実装した最小クライアント。Fabric の `minecraft:register` 応答、Keep Alive 応答、テレポート受諾、Player Loaded 送信を含む）。サーバーは従来の手組みクラスパス構成（`java/server-test/run-mp8b-server.py`、FIFO `/tmp/mp8b-cmd.fifo` 経由でコンソール操作）。

### 1台接続で確認できたこと ✅

- **ログイン確立とゲーム参加**: サーバーログに `ProbeBot[/127.0.0.1:…] logged in with entity id …` と `ProbeBot joined the game`。設定フェーズ（Known Packs 往復、Fabric チャンネル登録 `minecraft:register`）を完走し、プレイ状態で接続を維持（Keep Alive 応答正常、切断なし）。
- **enforce-secure-profile=true でも鍵なしオフラインログインはブロックされない**ことを確認（セッション6の容疑の1つを否定）。
- **車両スポーンの同期（S2C）**: コンソールから `execute as ProbeBot run ut spawn city_car` → サーバーが `Spawned ut:city_car as data object b15eb0a6-71d0-42e0-a166-e0285ed87315 (no entity created)`。リモートクライアントは `ultimate_transportation:vehicle_sync` スナップショットを受信し、内容（uuid・座標 (-0.5,-60.0,11.5)・速度 0.00・ドア/ライト False）がサーバーの `ut list` と完全一致。
- **乗車と入力駆動（C2S）**: `execute as ProbeBot run ut board` で乗車（seat 0）。クライアントから VehicleInputPayload（スロットル 1.0、10Hz、6秒＝60パケット）を送信 → サーバー側で車両が移動し、`ut list` で z=11.5 → 113.0・速度 12.0 m/s を確認。同期スナップショットでも移動が連続観測され、惰行込みの最終到達は z=270.5。
- **ドア/ライトのトグル同期**: 入力ペイロードのトグルで状態が反転し、スナップショットに `doors=True lights=True` として現れることを確認。
- **停止**: `execute as ProbeBot run ut stop` で速度 0.0 を確認。
- 途中の出来事: 参加直後の ProbeBot が夜間のゾンビに倒された（サバイバル・平原ワールド）ため、難易度を Peaceful・時刻を昼に変更し、リスポーン＋クリエイティブ化して検証を継続した（MOD とは無関係の検証環境側の事象）。

### 2台同時接続で確認できたこと ✅

- サーバーの max-players を 1 → 10 に変更して再起動し、ProbeBot と ProbeBot2（別名・別 UUID）が**同時に**参加（サーバーログに両者の `joined the game`）。
- **傍観者への同期**: ProbeBot2 は何も操作していないのに、サーバー再起動後に復元された既存車両（z=270.5、doors=True lights=True の永続化状態まで一致）のスナップショットを受信した。
- **他プレイヤーの運転の観測**: ProbeBot が乗車・運転した車両の移動（z=270.5 → 515.5、約245m）を ProbeBot2 がスナップショットで観測し、値はサーバーの `ut list` と一致。両クライアントの受信スナップショット（各313件）を `mp8-probe1-sync.jsonl` / `mp8-probe2-sync.jsonl` に保存。
- 乗車時の注意点（仕様どおりの挙動）: `ut board` は最寄りの車両を選ぶため、再参加直後の ProbeBot は新規スポーン車（z=273.8、未走行）ではなく隣にあった既存車両に乗車した。入力ペイロードの uuid 指定はサーバー側で無視され、乗車中車両が駆動された（セッション5で確立したサーバー権威の設計どおり）。

### 証拠ファイル

- `java/server-test/mp8b-server.log`（2台接続フェーズのサーバーログ）、`mp8-probe1.log` / `mp8-probe2.log`（各クライアントのプロトコルログ）、`mp8-probe1-sync.jsonl` / `mp8-probe2-sync.jsonl`（受信スナップショット全件）、`pyprobe2.py` / `run-mp8b-server.py`（検証基盤）。1台接続フェーズの数値は本節に転記した（同フェーズのクライアントログファイルは2台フェーズのログで上書きされたため、保持ファイルは2台フェーズ分）。

### 検証基盤側で見つけた不具合（MOD の不具合ではない）

- プローブのパケット ID 表の誤り（プロトコル774の名前付き jar 定義と実測で修正: PLAY S2C は Custom Payload=24、Keep Alive=43、Ping=59、Disconnect=32、Login=48、Player Position=70。C2S は Custom Payload=21、Keep Alive=27、Pong=44、Accept Teleportation=0、Player Loaded=43）。初回試行でサーバーから切断されたのはこの誤りが原因で、MOD の問題ではない。
- プローブの制御ファイル（/tmp/probe_cmd）を追記ではなく上書き（截断）したため行数カウンタと不整合になり、入力コマンドが1回無言で読み飛ばされた（追記運用に統一して解消）。

## 引き続き未検証（正直な記録）

- **グラフィカルな実クライアントでのマルチプレイ描画・乗車の目視確認は未実施。** 理由は MOD ではなく上記の実行環境のネットワーク権限（Java プロセスの直接 TCP が横取りされる）で、実クライアントはこの環境ではサーバーに到達できない。同期ペイロードの送受信・状態一致・入力駆動そのものは本セッションでプロトコルレベルで実証済み。描画自体はセッション5〜7でシングルプレイ（統合サーバー）にて実画面確認済みであり、同期データを受けて描く経路は同一コード。
- マルチプレイのスクリーンショットは取得できていない（実クライアントが参加できないため。架空の画像は作らない）。

## エンティティ監査 — 再実施（セッション8）

- 全ソース（Java/Rust/Bedrock/共通）＋セッション8の新規検証ドライバ（pyprobe2.py、run-mp8b-server.py）へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（生ログは `reports/ENTITY-AUDIT-raw.txt` に追記）。マルチプレイ時もスポーンは「data object (no entity created)」で、車両がエンティティ ID を持たないことをサーバーログで確認（ログイン時に割り当てられるエンティティ ID はプレイヤー本人のもので、車両ではない）。


---

# 割り込みセッション（2026-11-18）: 道路車両（city_car / city_bus）の作り込み検証

## ビルド・回帰
- `java/manual-build.sh` 再ビルド: javac エラー0（25クラス）、JAR **61,621 bytes**。MD5 `8414f9e105a177d8b29db036ea4735af`、server-test / client-test 両環境へ配置し一致確認。
- 専用サーバー回帰（`java/server-test/run-server-test3.py`）: 起動成功（32秒）、`ut list` / `ut help` 応答、正常停止 rc=0、done=True。

## ワールド内検証（実クライアント、Xvfb + xdotool 合成入力）

### city_car
- `road-04-car-front34.png`: 前方3/4。傾斜フロントガラス、ボンネット、ヘッドライト、グリル、ミラー、ホイールを確認。
- `road-05-car-side.png`: 側面。ガラス帯＋Bピラー、ドア表現、ホイール（ハブ付き）を確認。
- `road-06-car-rear34.png`: 後方3/4。リアガラス、テールランプ、ナンバープレートを確認。
- `road-08-car-cabin.png`: 車内カメラ（後席位置から前方）。前席2脚の背もたれ、センターコンソール、ダッシュボード、サイドガラス（半透明で外景が見える）、ドア内張りを確認。
- `road-07-car-driver.png`: 運転席一人称視点。フォロー配置は F3 デバッグで座席座標 (-8.1, 68.5, 45.8) と一致を確認。ただし視点が高く pitch=0 固定のため、画面内に見えるのは前方の路面とボンネット端のみで、ダッシュボード/ステアリングは視界下端外（特性として記録。部品自体は road-08 で確認）。
- `road-09-car-gscreen.png` / `road-10-car-gscreen-on.png`: G画面。ドア: 閉→開、ライト: OFF→ON の表示変化を確認。
- `road-11-car-doors-open.png`: ドア開状態の側面（開口部とスライドしたドアパネル）。
- `road-12-car-lights.png`: ライトON時の前方3/4（ヘッドライトグローの発光箱）。

### city_bus
- `road-13-bus-front34.png`: 前方3/4。フロントガラス、行先表示（黒箱＋アンバー帯）、前面ドア、側面ガラス越しに見える優先席色の座席を確認。スポーン文「Spawned ut:city_bus as data object … (no entity created)」も写っている。
- `road-14-bus-side.png`: 右側面。ガラス帯＋ピラー、クリーム帯、前後2か所の乗降口、ガラス越しの座席列を確認。
- `road-15-bus-rear34.png`: 後方3/4。後部パネル、後部ガラス、テールランプを確認（手前に写っている city_car はスポーン位置の重なりであり描画不具合ではない。当該車両は後に UUID 指定の `/ut remove` で削除した）。
- `road-16-bus-cabin.png`: 車内カメラ（最後部から前方）。2+2座席列、後席ベンチ、天井手すり2本と吊り手、縦ポール、両側ガラス、最奥の運転席エリアを確認。
- `road-17-bus-driver.png`: 運転席一人称視点。ダッシュボード上面とフロントガラス、行先表示の裏面が見える。視点が高いためステアリングは視界下端外（車と同じ特性）。
- `road-21-bus-doors-open.png`: ドア開状態の右側面（中乗り口の開口）。
- `road-22-bus-gscreen.png`: G画面で 車種: ut:city_bus / ドア: 開 を確認（road-21 の開口の裏付け）。

## 環境事故と復旧
- 検証途中で VM が再起動し、クライアント・Xvfb・xdotool と `/tmp/utbuild`（手動ビルドの作業領域）が消失した。xdotool は OS インテントの再生で復旧し、`/tmp/utbuild` は manual-build.sh の再実行で再生成した（JAR は同一サイズ 61,621 bytes で再現）。ワールドセーブと車両データは永続化されており無事だった。セッション6でも同様の再起動があり、既知の環境特性として扱う。

## エンティティ監査 — 再実施（割り込みセッション）
- 全ソース（Java/Rust/Bedrock/共通）へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（ENTITY-AUDIT.md 再実施8。生ログは `reports/ENTITY-AUDIT-raw.txt` に追記）。実行時の裏付けとして、バスのスポーン時にも「data object (no entity created)」が表示された。

## 未検証（本セッション）
- ドア開閉アニメーションの途中フレーム（車・バスとも両端状態のみ確認）。
- バス自体の走行（描画変更のみで物理は無変更。走行基盤はセッション5で city_car により検証済み）。
- ライトON時のバス前面グロー（車では確認済み。バスも同一描画方式だが個別撮影はしていない）。

---

# 継続セッション9追記（2026-11-18 夜）— インフラのワールド内連動検証 ✅（信号・発車ボード・駅停車）

これまでロジック層のみだったインフラ（`dev.ut.infra`: SignalLogic / DepartureBoard / Station）を、ワールド内で設置・連動させる実装を追加し、実クライアントで検証した。検証基盤は従来どおり（manual-build → 専用サーバー回帰 Run 3 → Xvfb + xdotool、検証ドライバは `java/client-test/drive9.sh`、セッションログは `java/client-test/world-session9.log`）。

## 本セッションで追加した実装

- `RouteNetwork`（Java）: 共通データ `common/routes-example.json` の loop line（全長 253.0 m、停車駅 Central / Harbor / Airport）を Java 側に内蔵。ポリラインの弧長計算・位置/方向の補間・最近点への射影を提供。
- `InfraManager`（Java、サーバー）: 路線をプレイヤー位置にアンカーし、(1) 閉塞信号の現示を **実際の鉄道車両の弧長位置** から SignalLogic で毎tick算出、(2) 発車ボードの行を DepartureBoard の時刻表計算＋実運行状態（接近中/停車中/運行中）から生成、(3) 自動運転（路線追従・駅停車・停車中ドア開・終点での折り返し）を実装。状態は新設の `InfraSyncPayload` でクライアントへ同期。
- `InfraRenderer` / `ClientInfraStore`（Java、クライアント）: 信号機（柱＋3灯ヘッド、現示色で点灯＋グロー）と駅発車ボード（駅名ヘッダー＋発車行＋状態行の **実テキスト描画**）を、車両と同じ独自描画パイプライン（WorldRenderEvents + debugQuads + テキスト描画コマンド）で描画。
- コマンド追加: `/ut infra anchor`（路線を現在位置に設置）、`/ut infra status`（信号現示・閉塞占有・ボード内容・自動運転状態をライブ表示）、`/ut infra auto`（最寄りの鉄道車両の自動運転をトグル）。`/ut help` にも追記。
- エンティティは使用していない（信号・ボードはデータ＋独自描画のみ。監査は再実施9）。

## ビルド・回帰

- `java/manual-build.sh`: javac エラー0件、**33クラス**（従来25）、最終JAR **82,532 bytes**。build/libs・server-test/mods・client-test/run/mods の MD5 一致を確認。
- 専用サーバー回帰（`run-server-test3.py`）: 起動（32秒）、MODロード、`[UT]` 初期化、定義7件、`ut list` / `ut help`（新規 infra 3行を含む全文）応答、正常停止 rc=0、`dev.ut` 起因の例外0件（ERROR は既知の Yggdrasil プロキシ起因のみ）。

## 検証シーン

- 既存ワールド「New World」の上空 y=109 に `/fill` で石プラットフォーム（x −12〜252、z −52〜52）を作成し、路線を (0.5, 111, 0.5) にアンカー（プラットフォーム表面が y=111 のため列車は表面に接地）。プラットフォームは検証用の足場であり MOD の機能ではない。
- commuter_train_front を Central 駅付近にスポーンし、`/ut infra auto` で自動運転を開始。以後、列車は Central → Harbor → Airport →（折り返し）→ Harbor → Central を繰り返し運行した。

## ワールド内で確認できたこと ✅（画面 + ログの両方で確認）

- **発車ボードの描画と時刻表表示**: Central 駅ボードに駅名「Central Station」、発車行「for Airport Station 9 min」、状態行（列車なし→運行中）が実テキストで表示され、サービス時計の進行で分数が 10 → 9 → 7 min と減少した（`infra-04-central-board-empty.png`、`infra-03-status-initial.png`）。
- **信号の現示変化（緑→赤）**: 列車が閉塞 [60,120) の外にいる間、信号1は緑灯（`infra-05-signal1-green.png`）。自動運転の列車が信号1を通過して同閉塞に進入すると、信号1は赤灯に変化し、列車が信号横を通過する画面とあわせて確認（`infra-06b-signal-pass.png`、`infra-06c-signal-red.png`）。
- **status 出力と実位置の一致**: 列車が arc 204.2（Airport へ走行中）の時点で、Signal 3 [180-240 m] が RED (block occupied)、Signal 2 が YELLOW、Airport ボードが「列車接近中 約49m」（253 − 204.2 = 48.8 m と一致）となった（`infra-07-status-running.png`）。別の時点では arc 62.1 で Signal 1 RED・Signal 0 YELLOW・Harbor ボード「列車接近中 約64m」（126.5 − 62.1 = 64.4 m と一致）。停車中は Harbor ボードに「停車中」、自動運転状態に「arc 126.5 dwelling at Harbor Station」と表示された。
- **駅停車の流れ**: 列車が Harbor 駅に停車し（駅ボードの目の前、ドア開状態）、発車後にボードの発車行が 9 min 表示へ更新された（`infra-08-harbor-3.png`、`infra-08-harbor-5.png`）。Central での出発時停車（ドウェル）も自動運転開始直後に確認（フィードバック文「dwelling at Central Station」）。
- **路線運行の継続性**: 検証中、列車は複数回往復し、各駅での停車・折り返しを繰り返した（status 出力の arc 値と各駅ボードの状態遷移で追跡）。

## 未検証・正直な記録（本セッション）

- **黄灯の実画面撮影は未達**（信号2/信号0の YELLOW は `/ut infra status` の出力で2回確認したが、撮影タイミングが合わず実画面では緑・赤のみ）。現示ロジック自体は status 出力と実位置の一致で裏付け済み。
- 停車中ドア開の近距離撮影は、カメラ位置が信号頭部の裏側に重なり不鮮明（`infra-09-harbor-dwell-*.png`）。駅停車そのものは `infra-08-harbor-3.png` と status 出力（停車中表示）で確認済み。
- 発車ボードの分数は時刻表（ダイヤ）ベースの計算で、自動運転列車の実到着時刻とは連動していない。連動しているのは状態行（接近中/停車中/運行中）と信号現示。ボードの「due」表示はダイヤ上の発車時刻到来を意味する。
- 路線のアンカーと自動運転状態はセッション内のみ（ワールド保存の対象外。再参加時は `/ut infra anchor` の再実行が必要）。
- プラットフォーム等の駅構造物（ホームのブロック建築）は MOD の機能ではなく、検証用の `/fill` 足場で代替した。ホームドア連動は未実装（従来どおり）。
- 信号・ボードの描画は路線アンカーを中心とする 320 m カリング内のみ。路線は単一路線（loop line）のみで、複数路線・分岐には未対応。

## セッション9のスクリーンショット一覧（`screenshots/`、全て実画面）

- `infra-04-central-board-empty.png`: Central 駅の発車ボード（駅名・発車行・状態行の実テキスト）と、右端に信号0の緑灯。
- `infra-05-signal1-green.png`: 信号1の緑灯（列車は閉塞外）。
- `infra-06b-signal-pass.png` / `infra-06c-signal-red.png`: 列車の閉塞進入で赤灯に変わった信号1と、通過する列車。
- `infra-07-status-running.png`: `/ut infra status`（Signal 3 RED・Signal 2 YELLOW・接近中 約49m）。
- `infra-08-harbor-3.png`: Harbor 駅に停車中の列車と駅ボード。`infra-08-harbor-5.png`: 発車後の列車と更新されたボード。
- `infra-03-status-initial.png`: 設置直後の status（全信号 GREEN・列車なし）。
- その他: `infra-00*.png`（タイトル〜参加）、`infra-01/02*.png`（足場構築）、`infra-09-harbor-dwell-*.png`（近距離撮影・信号裏で不鮮明）、`infra-10-signal3-*.png`（黄灯狙い・不達）、`infra-11-pause.png`（終了メニュー）。

## エンティティ監査 — 再実施9

- 全ソース（Java/Rust/Bedrock/共通）＋検証ドライバ `drive9.sh` へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（ENTITY-AUDIT.md 再実施9）。新規コードの "entity" 言及は `InfraManager` の `ServerPlayerEntity`（プレイヤー本人）のみ。

---

## 追加セッション（航空・水上の作り込み）— 検証記録

実施: 2026-11-18 夜（前任セッション: 実装＋飛行機撮影）→ 2026-11-19 00:20〜00:37 JST（継続セッション: 現状確認・再ビルド・サーバー回帰・フェリー実地検証・記録）。対象は Java 版 `VehicleRenderer.java` の航空（ut:small_plane）・水上（ut:ferry）分岐。

### ビルド・回帰（継続セッションで再実施）
- `java/manual-build.sh`: javac OK（33クラス）、JAR **88,558 bytes**。前任セッションのビルド（15:17）と同サイズで再現し、md5 一致のものを server-test / client-test の mods へ配置。
- 専用サーバー回帰（Run 3相当）: 起動 OK（74秒）、`[UT] ULTIMATE TRANSPORTATION initialized (entity-free transport)`、定義7件ロード、`ut list` / `ut help` 応答、正常停止 rc=0（`java/server-test/server-test-run3.log`）。

### 検証済み（実画面・ログで確認）
- **飛行機の外観**: 前任セッション撮影の `airship-01-plane-front34.png`（前3/4: ノーズカウル・プロペラ・高翼・固定脚）、`airship-03-plane-side.png`（側面: ストライプ・ガラス帯・尾翼）をコードと照合。継続セッションでもスポーン個体（-7.5, 68.0, 53.5）の表示を再確認（`airship-13-plane-recheck.png`、夜間・降雪下のため暗いが機体形状と翼を確認）。
- **飛行機の客室**: `airship-12-plane-cabin-v2.png` で後席から前席2脚・センターコンソール（赤いスロットルノブ）・計器パネル背面・天井ライト・風防を目視確認。
- **フェリーの外観（新モデル）**: `ferry-40-ext-final.png` で全体像を確認（白い上部構造物と窓帯、ティール帯のファンネル、デッキハウス屋根の橙色救命いかだ、後部デッキのベンチ、ブルワークのティール手すり、喫水線の防汚帯と舷窓列）。部分撮影: `ferry-01-topdown.png`（真上: デッキハウス屋根といかだ）、`ferry-08-broadside-w.png`（西側: 窓帯・ガラス・ファンネルのティール帯）。
- **フェリーのブリッジ内装**: 運転席視点 `ferry-28-sailing.png`（航行中: 前面窓帯＋中央ピラー、ヘルムコンソールの緑レーダー画面と青い計器チップ）と、室内カメラ `ferry-19-bridge-interior.png`（舵輪・コンソール・前面窓越しのマスト）で確認。
- **フェリーの船内客室**: `ferry-20-cabin-interior.png` で 2+2 のティール座席列・クリーム色壁ライナー・ティールの壁帯・舷窓を目視確認。
- **フェリーの乗船・航行・停止**: `/ut board` で運転席（seat 0）に乗船 → W 入力で航行し、`/ut list` 実測で (48.5, 59.0, 152.6) → 途中 (48.5, 59.0, 176.4) speed=3.2 m/s → 最終 (48.5, 59.0, 227.1) speed=0.0（`/ut stop` 後）。航行距離 **74.5 m**、航行中 y=59.0 を維持（浮力・喫水の再確認）。ログ: `java/client-test/world-airwater.log`（15:24 / 15:31 / 15:33 の各 `ut list` 出力）。
- **後進がないことの確認**: S キーはクライアント入力でブレーキ割当（`UltimateTransportationClient.java`）。S を8秒保持してもフェリーは動かず、仕様どおりであることをコードと実測の両方で確認。

### 未検証・制限（正直な記録）
- **デッキハウスラウンジ内装は部分確認に留まる**: `ferry-22-lounge-interior2.png` に座席背面（ティール）と内装面が写るが、ラウンジ全体を確定できる構図は得られなかった。実装はコードで確認済み。
- **飛行機コックピットは部分確認**: `airship-08-cockpit-v3.png` で風防とパネル下部は見えるが計器の判読はできない。計器・ヨーク・スロットルは客室側ショット（`airship-12`）とコードで確認。
- **プロペラ回転の実画面は未検証**（クライアント側アニメーションとして実装。静止画では判別できなかった）。
- フェリーの停止位置は峡谷状の狭窄部で、地形・樹木の遮蔽により外観の複数アングル撮影は断片的になった。地形衝突・座礁処理なしは既知の制限（セッション6から継続）。氷結した水面付近でも y は水面スキャンに従い 59.0 を維持した。
- 撮影時の操作ミス記録: 一度ポーズメニュー（Game Menu）を開いたまま入力し航行しなかった（`ferry-25/26` はその画面）。メニューを閉じて再実施し、上記のとおり航行を確認した。`ferry-02〜07, 11〜12, 30〜39` の多くは地形・樹木に遮られた不成立ショット。

### 本セッションのスクリーンショット一覧（`screenshots/`）
- 飛行機（前任撮影）: `airship-01-plane-front34.png`, `airship-02-plane-front34-close.png`, `airship-03-plane-side.png`, `airship-03b-plane-side-east.png`, `airship-04-plane-rear34.png`, `airship-05-plane-cockpit.png`, `airship-07-cockpit-v2.png`, `airship-08-cockpit-v3.png`, `airship-11-plane-cabin.png`, `airship-12-plane-cabin-v2.png` ほか
- 飛行機（継続で再確認）: `airship-13-plane-recheck.png`
- フェリー: `ferry-01-topdown.png`（真上）, `ferry-08-broadside-w.png`（西側部分）, `ferry-10-bridge-view.png`（乗船直後の運転席視点）, `ferry-19-bridge-interior.png`（ブリッジ室内）, `ferry-20-cabin-interior.png`（船内客室）, `ferry-22-lounge-interior2.png`（ラウンジ部分）, `ferry-28-sailing.png`（航行中の運転席視点）, `ferry-40-ext-final.png`（外観全体像）

## エンティティ監査 — 再実施10

- 全ソース（Java/Rust/Bedrock/共通）へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（ENTITY-AUDIT.md 再実施10、生出力 `reports/ENTITY-AUDIT-raw-airwater.txt`）。新規の航空・水上描画コードの "entity" 言及はなし（一致は従来分のみ）。

---

# セッション10追記（2026-11-19 未明）— Bedrock版の拡充

## Bedrock — 静的検証＋ロジック実行検証 ✅（実機は未検証のまま）

- `node --check` による `scripts/main.js`（31,325 bytes）の構文チェック: **OK**。
- **ロジック実行ハーネス `bedrock/tests/logic-test.mjs` を新設し、全チェック合格（exit 0）**。`@minecraft/server` / `server-ui` をスタブ化して main.js を実際にモジュールとして読み込み、純粋ロジックを実行検証した:
  - 車両定義パリティ: 共通データ `common/vehicle-definitions.json` の全7種について、最高速度・加速度・ブレーキ・座席数・先頭座席の役割・動力種別・連結可否・パターン有無（7種×9項目）。
  - 時刻表計算: Rust ut-core `signal` テストと同一ベクトル（`nextDepartures(0,600,300,1000,3) = [1500,2100,2700]` 等）と、ループ線ボード（間隔1200秒で2行目が「約20分後」）。
  - 路線幾何: ループ線全長 252.98m、Harbor 弧長 126.49m（Java RouteNetwork と一致）、バス路線 55.03m・2停留所。
  - 信号: 60m閉塞×5、列車 126.49m 位置での占有（閉塞2のみ）と現示（対象=RED、手前=YELLOW、他=GREEN）。
  - 模擬運行: t=10s で走行中・弧長約8.43m、t=160s で Harbor 停車中、t=400s で運行終了、t=1210s で次便運行中。状態行（停車中 / 列車接近中 約126m）と信号行（Signal 3 赤＋在線、Signal 2 黄、Signal 1 青）の文言まで検証。
  - 永続化: スタブ Dynamic Properties への保存→復元の往復（保存チャンクが 32,767 文字未満であることを実測）、車両インデックス、空席割り当て（空→0、0・1使用中→2、満席→-1）。
- manifest 整合の機械検証: 両 manifest の JSON パース OK、BP→RP 依存 UUID が RP ヘッダー UUID と一致、バージョン（0.2.0）一致、モジュール UUID の重複なし、スクリプトエントリの実在を確認。
- `.mcaddon` を再生成（**12,744 bytes、12エントリ**、更新版 main.js 31,325 bytes の同梱を `unzip -l` で確認）。

## エンティティ監査 — 再実施11

- 全ソース（Java/Rust/Bedrock/共通）へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（ENTITY-AUDIT.md 再実施11、生出力は `reports/ENTITY-AUDIT-raw.txt` に追記）。Bedrock 固有パターン（`spawnEntity` / `summon` / `spawnParticle` / `.spawn(`）でも一致は禁止宣言コメントのみ。Bedrock のエンティティ定義ファイルも 0 件のまま。

## 未検証項目（セッション10時点）

| 項目 | 状態 |
|---|---|
| Bedrock版の実機（PC/モバイル/コンソール）動作 | **未検証**（フォーム表示・ブロック再配置・保存復元の実挙動は未確認。検証は構文＋ロジック実行＋パッケージングまで） |
| Bedrock版の Realms 動作 | **未検証**（安定APIのみ使用し制約は回避設計だが、実機確認なし） |
| Bedrock版の発車案内ライブ状態と実車両の連動 | 未実装（ライブ状態は模擬運行＝決定的計算に基づく） |
| Bedrock版の飛行物理・浮力モデル | 未実装（飛行機はステップ移動＋高度ステップ、フェリーは水面スポーン前提） |

---

# セッション11追記（2026-11-19 未明）— Horizon/Rust側の拡充

## Rust — cargo build / cargo test ✅（Horizon実機は未検証のまま）

- `cargo build --workspace`: **成功（警告なし）**。
- `cargo test --workspace`: **全38件合格**（開始時 23件 → +15件、既存23件は無変更で全合格）。
  - ut-core 34件（従来20件）: 新規 `network` 4件（ループ線幾何が Java/Bedrock と一致＝全長 252.98m・Harbor 弧長 126.49m・オフセット 0/150/300 秒、端点/中点の位置、弧長射影の往復、方向とヨー）、新規 `autopilot` 5件（駅での投入は停車＋ドア開から、途中投入は次の駅を目標、終点超過では折り返し投入、全区間走行で各駅停車と終点折り返しを確認、巡航速度の二重キャップ、ヨーの前方ベクトルが進行方向と一致し Minecraft ヨーの符号反転であること）、`signal` +3件（均等閉塞分割と現示、実況ステータスの全分岐＝停車中/接近中 約49m/運行中/列車なし、両方向時刻表＋実況行のボード生成）、スナップショット +2件（車両・編成・路線の保存→復元の往復と復元後の編成追従の継続、未知バージョンの拒否）。
  - ut-horizon-adapter 2件（従来1件）: 新規の自動運転統合テスト（モックホストで tick を回し、Central 停車・ドア開 → 発車 → 路線沿い走行・ドア閉・速度>0、乗客の座席テレポートが路線に追従、解除まで）。
  - ut-render 2件（従来どおり）。
- clippy: このVMの Rust は apt 導入で rustup 管理ではなく clippy コンポーネントが無いため**実行不可**（代替として `cargo build` の警告ゼロを確認）。
- `horizon-mod.toml`: python `tomllib` でパース成功。実スキーマ（`id`/`name`/`version`/`api = "0.2"` ＋ `[native]`）への書き換えを確認。コミットピン（horizon / mixins）はプレースホルダのため**実機ロードは未検証**（記入が梱包時の必須作業）。
- 検証中に検出・修正した不整合: コア内部ヨー規約と Minecraft ヨー規約の混在で自動運転時の座席位置が路線からずれる問題（アダプタの自動運転テストで検出 → `Autopilot::yaw` をコア規約に統一し、境界変換をドキュメント化。再テストで全合格）。

## エンティティ監査 — 再実施12

- 全ソース（Java/Rust/Bedrock/共通）へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（ENTITY-AUDIT.md 再実施12、生出力は `reports/ENTITY-AUDIT-raw.txt` に追記）。Rust 側の `spawn` 一致は `TransportWorld::spawn`（`VehicleState` のデータ登録API）と禁止宣言コメントのみ。新規モジュール（network / autopilot）は座標計算と状態機械のみ。

## 未検証項目（セッション11時点）

| 項目 | 状態 |
|---|---|
| Horizon版の実機（Horizon本体）動作 | **未検証**（検証は cargo build/test とドキュメント照合まで。実バインディングは mod_api 確定後） |
| horizon-mod.toml の実機ロード | **未検証**（コミットピンがプレースホルダ。実スキーマ形状と TOML 構文のみ確認済み） |
| アダプタの路線アンカー変換（Java版相当） | 未実装（路線座標＝ワールド座標として扱う） |
| clippy による静的検査 | 実行不可（本環境のツールチェーンに clippy が無い） |

---

# 修正・再検証ラウンド追記（2026-11-19 未明）— 既知の未検証項目6件の消化

既存ワールド「New World」で、セッション5〜11に残っていた未検証・軽微不具合6件を対象に再検証した。新機能は追加していない。検証基盤は従来どおり（manual-build → 専用サーバー回帰 Run 3 → Xvfb + xdotool、ドライバ `java/client-test/drive-fix.sh`、ログ `java/client-test/world-fix.log`）。

## ビルド・回帰

- コード変更は `VehicleControlScreen.java` の1件のみ（項目6）。`java/manual-build.sh`: javac OK（33クラス）、JAR **88,558 bytes**、build/libs・server-test/mods・client-test/run/mods の MD5 一致。
- 専用サーバー回帰（`run-server-test3.py`）: 起動32秒・MODロード・定義7件・`ut list` / `ut help` 応答・正常停止 rc=0 **合格**。
- 検証途中で VM が再起動し、JDK・xdotool・/tmp/utbuild が消失（既知の環境特性）。apt で openjdk-21-jdk-headless / xdotool / xvfb を再導入し、manual-build で再生成して復旧（同一ソースから JAR を再現、回帰は再生成前に変更コードで合格済みのものを有効とした）。ワールド・車両データは無事だった。

## 項目1: 信号の黄灯（YELLOW）の実画面撮影 ✅ 解消

- セッション9で status 出力でのみ確認していた黄灯を実画面で撮影。信号1（閉塞 [60,120) の入口）を見張るカメラ位置 (51.2, 114.6, 12.7) から連写し、自動運転列車が Harbor 停車中（閉塞 [120,180) を占有 → 信号1は YELLOW の条件）に中段ランプが黄色に点灯＋グローするフレームを得た（`screenshots/fix-01-signal-yellow.png`）。
- 同一セッションで信号1の赤（列車が閉塞 [60,120) 進入時、`fix-01a-signal1-view.png`）と緑（連写序盤のフレーム）も撮影しており、3現示すべてが実画面で揃った。現示と実位置の一致は status 出力でも再確認した（例: 列車 arc 251.2 で Signal 3 YELLOW・Signal 4 RED）。

## 項目2: ドア開閉の途中フレーム ✅ 解消

- Harbor 駅の側方カメラ (123.5, 111, 48.1) から停車の一連を連写（`java/client-test/burst-fix/door-*.png`、約1.5秒間隔×30枚）し、次を得た:
  - 開き始めの中間状態: 両パネルの間隔 約0.2m（`fix-02-door-midslide.png`）。
  - 全開状態: 開口部から車内（優先席の橙色など）が見える（`fix-02c-door-fullopen.png`）。
  - 閉まりかけの中間状態: 発車直後で列車が動き出しつつ、パネル間隔 約0.35m（`fix-02b-door-midslide-closing.png`）。
- 閉状態はセッション7で確認済み。ドアアニメーション（クライアント補間 約0.5秒）の両端と中間がすべて実画面で揃った。

## 項目3: 走行中のパンタグラフ上昇 ✅ 解消

- 線路脇（arc 約95m地点の側方 8m）に石柱の足場カメラ (93.5, 116, 23.5) を置き、駅間を走行中の自動運転列車を連写（`burst-fix/panto2/`）。通過フレーム（`fix-03-pantograph-raised.png`、拡大 `fix-03b-pantograph-raised-crop.png`）で、パンタグラフの菱形が停車時（`fix-02c-door-fullopen.png` の拡大と比較）より高く・細く、接触帯が上昇していることを目視確認した。コード上の raise 係数（停止時 0.35 → 5 m/s 以上で 1.0）と一致する見え方である。通過時の列車速度は自動運転の巡航（上限 12 m/s）で、status 出力でも走行中であることを確認した。
- なお第1回の連写は VM 再起動で消失したため、復旧後に再撮影したものが本証跡である。

## 項目4: 編成での `/ut stop` 完全停止の追跡 ✅ 解消

- commuter_train_front（8d040aeb）＋ commuter_train_car（25368574）をスポーンし `/ut couple` で2両編成を組成。先頭車に乗車して W 入力で走行: `/ut list` 実測で両車 8.4 m/s、車間 20.8m（設計どおりのトレイル間隔）を維持。
- `/ut stop` を発行し、`/ut list` で追跡: 1回目は (88.5, speed 8.4) → (198.6, **speed 0.0**) / 後続車 (177.6, **0.0**) と両車の完全停止を確認（ログ時刻 16:25:52 → 16:26:13）。2回目は速度推移 **4.1 → 0.0 m/s**（両車とも同値、16:27:24 → 16:27:31）を記録した。
- 観察: `/ut stop` はフィードバック文を返さない（チャットログで実行自体は確認できない）。また発行直後の最初の試行ではブレーキが効かず、再試行で効いたように見える場面があった。クライアントの入力パケットが brake フィールドを上書きする可能性が考えられるが、2回とも最終的に完全停止したため実害は確認されなかった。仕様として記録する（`/ut leave` もフィードバックなし）。

## 項目5: city_bus の実走行 ✅ 解消

- 道路セッションで未実施だったバス自体の走行を実施。city_bus（2aaa8c29）をプラットフォーム上にスポーンし乗車、W 入力で走行: `/ut list` 実測で (150.5, 111, -26.5) → (214.0, 111, -26.5) **speed 13.5 m/s**。その後 `/ut stop` で **speed 0.0** の停止を確認（最終位置 (340.2, 111, -26.5)、総走行 約190m）。
- バスはプラットフォーム端（x=252）を越えても y=111 のまま直進した（車両が地形追従しない既知の特性）。走行中のスクリーンショット（`fix-05-bus-driving.png`）はゲーム内夜間の運転席視点で暗いため、主証跡は `/ut list` のログである。

## 項目6: G画面のスロットル行とボタンの重なり ✅ 修正・解消

- 原因: `VehicleControlScreen.render` のステータス表示ブロック（開始位置 height/2−110、行間14px×6行）の最終行（スロットル）が、ボタン行（height/2−10 開始、高さ20px）と約3px重なっていた。
- 修正: 表示開始位置を **height/2−124** に変更（14px 上へ移動）。スロットル行とボタン行の間に約11px の隙間を確保した。
- 再確認: 再ビルド＋専用サーバー回帰合格のうえ、バス乗車中に G画面を開き、スロットル行（0.00）がボタン行と重ならず表示されることを実画面で確認（`fix-06-control-screen.png`）。タイトル行は画面上端近くに表示されるが、欠けや重なりはない。

## エンティティ監査 — 再実施13

- 全ソース（Java/Rust/Bedrock/共通）＋検証ドライバ `drive-fix.sh` へ grep 再検査: エンティティ生成・登録パターンの実コード一致 **0件**（ENTITY-AUDIT.md 再実施13、生出力は `reports/ENTITY-AUDIT-raw.txt` に追記）。実行時もスポーンのたびに「Spawned … as data object … (no entity created)」が表示された。

## 本ラウンドのスクリーンショット一覧（`screenshots/fix-*.png`、全て実画面）

- `fix-01-signal-yellow.png`: 信号1の黄灯（中段ランプ点灯＋グロー）。`fix-01a-signal1-view.png`: 同位置での赤灯。
- `fix-02-door-midslide.png`: ドア開き始め（間隔 約0.2m）。`fix-02b-door-midslide-closing.png`: 発車時の閉まりかけ。`fix-02c-door-fullopen.png`: 全開（車内が開口部から見える）。
- `fix-03-pantograph-raised.png`: 走行中列車のパンタグラフ上昇。`fix-03b-pantograph-raised-crop.png`: その拡大。
- `fix-04-consist-driving.png`: 編成走行中の運転席視点（夜間）。`fix-05-bus-driving.png` / `fix-05b-bus-stopped.png`: バス走行中/停止後の運転席視点（夜間）。
- `fix-06-control-screen.png`: 修正後の G画面（スロットル行とボタンの重なりなし）。
- その他: `fix-00*.png`（タイトル〜参加、再起動後の再参加含む）、`fix-02a-harbor-camera.png`（Harbor カメラ設置直後）、`fix-03a-panto-camera.png`（足場カメラ）、`fix-07-pause.png` / `fix-08-title-back.png`（終了時）。

## 未検証項目（本ラウンド時点）

| 項目 | 状態 |
|---|---|
| グラフィカルな実クライアントでのマルチプレイ目視確認 | **未検証のまま**（同期機構はセッション8でプロトコルレベル実証済み。本環境ではユーザーが「Direct network protocols」を有効化すれば実施可能） |
| Bedrock 実機・Realms 動作 | **未検証のまま**（セッション10の記録どおり） |
| Horizon 実機動作 | **未検証のまま**（セッション11の記録どおり） |
| `/ut stop` のブレーキが初回試行で効かない場合がある現象 | **磨き込みセッションで解消**（原因をコードで特定し、ブレーキ保持フラグで修正。キー押下継続中の stop でも完全停止を実証。下記セクション参照） |
| 飛行機コックピットの計器プレート面の判読 | **未検証のまま**（パネル・ヨーク・スロットルは撮影済み。計器プレートは前方移動後も判読できず、原因は未特定。下記セクション参照） |

## 追加の磨き込みセッション（2026-11-19）

最終 JAR: 92,666 bytes（34クラス）、MD5 `431e8b88659eab63a69cf5c98e34ce91`（ビルド成果物・専用サーバーテスト・クライアント配置の3箇所一致）。専用サーバー回帰（Run 3相当）は変更のたびに実施し、最終 JAR でも合格（起動・初期化・7定義ロード・`ut list`/`ut help` 応答・正常停止 rc=0）。ワールド内検証の主ログは `java/client-test/world-polish.log`（時刻は UTC、JST = UTC+9）。

### 項目1: 発車ボードの実到着予測連動
- 実装: `InfraManager.predictDepartureS` が自動運転の状態機械コピーを前進シミュレーション（dt 0.1s、上限1200s）して次回発車までの実秒数を予測。ボード行は自動運転が担う方向では予測値＋`(live)` 明記（実秒→サービス分は72秒/秒換算でダイヤ行と同速度）、無い方向はダイヤ行にフォールバック。
- 検証: `/ut infra anchor` → `/ut infra auto`（Harbor 停車中から開始）→ 約78秒間に12回 status ポーリング。全行 `(live)` で約6.5秒ごとに7〜8サービス分減少。Airport の Central 行 19→11→4分（実況 約107m→約38m と連動）、Central の Airport 行は到着・停車（arc 0.0）と同時に `due (live)`。発車後は次周回の予測へ更新。描画ボードにも `(live)` 行を確認。
- 証跡: `screenshots/polish-01-board-live.png`（Harbor 駅ボードに「78 min (live)」「27 min (live)」と実況「運行中」）、`world-polish.log` の status 出力列。

### 項目2: /ut stop のフィードバックとブレーキ上書き対策
- 原因特定（コード）: クライアントはキー押下中は毎tick入力パケットを送り、解放時に全ゼロを1回送る。サーバー受信側は throttle/brake を無条件代入していたため、stop の brake=1.0 が後続パケットで上書きされ得た。さらに stopRiding は編成先頭ではなく乗車車両にブレーキをかけていた（追随車は積分されず無効）。stop/leave のフィードバック文も存在しなかった。
- 修正: `VehicleState.stopHold`（実行時のみ）を追加。stop は編成先頭へ brake=1.0＋保持を設定しフィードバックを返す（自動運転中は無効である旨を明示）。入力受信は保持中スロットル/ブレーキを無視し、「速度0＋スロットルなしパケット」で解除。降車時は次tickで自動解除。leave にもフィードバック追加、未乗車時はエラー文。help の stop 行も更新。
- 検証（city_car、Wキー物理押下を継続したまま＝スロットル1.0パケットが流れ続ける状態）: `/ut stop` → フィードバック「Stopping ut:city_car (17.9 m/s) — brake hold engaged…」→ 約7秒で 0.0 m/s、再加速なし。キー解放→再押下で保持解除され再走行（12.7 m/s）。2回目の stop も 13.7 m/s → 0.0 m/s。`/ut leave` →「Disembarked from ut:city_car.」、未乗車の leave/stop →「You are not riding a vehicle.」を確認。検証車両は削除済み。
- 証跡: `world-polish.log` 16:41〜16:42 UTC の一連の CHAT 行と `/ut list` 出力、`screenshots/polish-00-boarded-car.png`。

### 項目3: インフラ状態の永続化
- 実装: 新規 `InfraPersistentState`（車両と同じ Codec 方式、キー `ultimate_transportation_infra`）。アンカーと自動運転状態（arc/方向/目標駅/停車状態/停車tick/速度）を保存。変更のたびに dirty。復元された自動運転は対象車両の出現時に tick が引き継ぎ、現れなければサーバーtick 200 で破棄。
- 検証: アンカー (0.5, 111.5, 0.5)・自動運転 Harbor 停車中（arc 126.5）で保存・終了 → `saves/New World/data/ultimate_transportation_infra.dat` の生成と NBT キー（anchorSet, anchorX/Y/Z, autopilots, arc, targetStop, dwelling, dwellTicks, speed）を確認。再参加後はコマンド再発行なしでアンカー・`(live)` 行が復元され、自動運転は Harbor 停車から再開→Central 折り返し→Harbor 方面へ運行継続（arc 9.6→4.2 のポーリングで確認）。
- 証跡: `screenshots/polish-03-infra-restored.png`（復元後、Harbor に停車中の列車と `(live)` 行ボード）、`world-polish.log` 16:46〜16:48 UTC。
- 備考: アンカーは本検証で (0.5, 111.5, 0.5) に再設定された（セッション9の (0.5, 111.0, 0.5) から 0.5 上方。プレイヤーが空中で設定したため。信号・ボード・列車はすべて新アンカー基準で整合）。

### 項目4: 残りショットの再挑戦
- フェリー ラウンジ: `screenshots/polish-04-ferry-lounge.png` でデッキハウス内から座席4列・両舷の窓帯と柱・床・天井を撮影（従来の部分確認から前進）。構図上の注記: 上部フレームに屋根端と救命いかだキャニスタが入り込む。別角度の `polish-04b-ferry-lounge.png` も取得。
- 飛行機コックピット: `screenshots/polish-05b-plane-cockpit.png` / `polish-05e-plane-cockpit.png` でパネル・グレアシールド・デュアルヨーク・赤いスロットルノブ・座席を明確に撮影。ただし計器プレート5面（水色×3・白・琥珀）は、プレート前方移動（z 2.15→2.31、0.17→0.19、再ビルド＋回帰＋クライアント再起動を2回）後も判読できず、画素レベルでも計器色が検出されなかった（`polish-05c` / `polish-05d` / `polish-05e`）。前方から風防越しの `polish-05f-plane-front-glass.png` でも判読不可。原因（パネル板/風防ガラスとの重なり）は方式上限内で特定できず、**計器プレート面の判読は未検証のまま**とする（実装はコードで確認済み）。

### エンティティ監査（再実施14）
全ソース＋新規ドライバ `drive-polish.sh` を再検査し、実コード一致 0 件（詳細は ENTITY-AUDIT.md 再実施14）。本セッションでもスポーン時に「(no entity created)」表示を確認。

---

# セッション12追記（2026-11-19 未明）— 総合テスト（最終回帰）とリリース準備

新機能は追加していない。3環境の最終成果物で回帰を一通り再実行した。検証ドライバは `java/client-test/drive-final.sh`、クライアントログは `java/client-test/world-final.log`（時刻は UTC、JST = UTC+9）。

## Java — 最終回帰 ✅

- **再ビルド**: `java/manual-build.sh` で javac OK（**34クラス**）、JAR **92,666 bytes**（磨き込みセッションの最終 JAR と同サイズで再現）。MD5 `0fa50c94c11c72d782c02bb79496a070` を server-test/mods と client-test/run/mods へ配置し一致確認（MD5 自体は zip タイムスタンプで変わるため参考値）。
- **専用サーバー回帰（Run 3相当、`run-server-test3.py`）**: 起動30秒・`[UT]` 初期化・定義7件ロード・`ut list` / `ut help` 応答・正常停止 rc=0 **合格**（ログ `server-test-run3.log` を本セッション分で更新）。Yggdrasil 公開鍵取得の SSL エラーは従来どおり環境のネットワーク権限起因で、MOD の初期化・コマンドには影響なし。
- **ワールド内スモーク確認**（既存ワールド「New World」、実クライアント）:
  - `/ut list`: 既存車両10台が復元表示。**自動運転列車（e3d60ff9）がコマンド再発行なしに走行中**（6.8 m/s）で、インフラ永続化と自動運転の継続を最終ビルドでも確認。
  - `/ut infra status`: アンカー (0.5, 111.5, 0.5) 復元、信号は GREEN / YELLOW / RED（block occupied）/ GREEN / GREEN の3現示、発車ボードは全行 `(live)`（Central 31分・Harbor 56分/5分・Airport 81分、実況「運行中」「停車中」付き）、自動運転は Harbor 停車中（arc 126.5）と表示。
  - 車両スモーク: `/ut spawn city_car` → 「Spawned … as data object … (no entity created)」→ `/ut board`（seat 0）→ W入力で走行（実測 11.0 m/s、z −29.5 → −94.9）→ G画面を開き表示を確認（速度 8.0 m/s = 29 km/h・位置・yaw・ドア閉/ライトOFF・スロットル 0.00、ボタン行との重なりなし。`screenshots/final-02-control-screen.png`）→ `/ut stop` でフィードバック文「Stopping ut:city_car (7.0 m/s) — brake hold engaged…」が表示され、**0.0 m/s の完全停止**を確認（最終位置 z −216.9）。`/ut leave` のフィードバックと `/ut remove` による検証車両の削除も確認。
  - 自動運転列車は本セッション中も (225.6, 111.5, 5.5) → Harbor 停車 → (120.5, 111.5, 40.5) → (240.5, 111.5, 0.5) と運行を継続した（各 `/ut list` 出力で追跡）。
  - スクリーンショット: `screenshots/final-00-joined.png`（参加直後）、`final-01-car-spawned.png`、`final-02-control-screen.png`、`final-03-autopilot-train-harbor.png`（Harbor 付近を走行中の自動運転列車の近接画）。発車ボードの描画そのものは磨き込みセッションの `polish-01-board-live.png` で確認済みで、本セッションでは status 出力の (live) 行で裏付けた。
  - 終了時: ワールドを保存してタイトルへ戻り、クライアントと Xvfb を停止（Java プロセスなしを確認）。

## Bedrock — 最終回帰 ✅（実機/Realms は未検証のまま）

- `node --check bedrock/behavior_packs/ut_bp/scripts/main.js`: **OK**。
- ロジック実行ハーネス `bedrock/tests/logic-test.mjs`: **全99チェック合格**（ALL CHECKS PASSED）。
- `.mcaddon` 再生成: **12,120 bytes、12エントリ**（ファイル5件＋ディレクトリ7件、非圧縮合計 33,555 bytes）。展開してセッション10の配布物と全ファイル diff 一致を確認（サイズ差 12,744 → 12,120 は zip メタデータのみ）。再生成したものを正式配布物として差し替えた。パックバージョンは BP/RP とも **0.2.0**。

## Rust — 最終回帰 ✅（Horizon 実機は未検証のまま）

- 本セッション開始時点で VM 再起動により apt 導入の Rust ツールチェーンが消失していたため、apt で cargo/rustc **1.75.0** を再導入した（従来と同一バージョン）。
- `cargo build --workspace`: **成功**。
- `cargo test --workspace`: **全38件合格**（ut-core 34＋ut-horizon-adapter 2＋ut-render 2、失敗0）。

## エンティティ監査 — 再実施15（最終回）

- 全ソース＋新規ドライバ `drive-final.sh` を再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施15）。初回から最終回まで全15回を通じて 0 件を維持。実行時もスポーンのたびに「(no entity created)」が表示された。

## 未検証項目（セッション12時点・最終）

| 項目 | 状態 |
|---|---|
| グラフィカルな実クライアントでのマルチプレイ目視確認 | **未検証のまま**（同期機構はセッション8でプロトコルレベル実証済み。本環境ではユーザーが「Direct network protocols」を有効化すれば実施可能） |
| Bedrock 実機・Realms 動作 | **未検証のまま**（構文・ロジック実行・パッケージングまで検証済み） |
| Horizon 実機動作 | **未検証のまま**（cargo build/test とドキュメント照合まで。マニフェストのコミットピンはプレースホルダ） |
| 飛行機コックピットの計器プレート面の判読 | **未検証のまま**（パネル・ヨーク・スロットルは撮影済み。計器プレートは実装をコードで確認済みだが判読可能な実画面は未達） |
| Java版 Gradle ビルド | **未検証のまま**（本環境のネットワーク権限起因でデーモン通信が成立しない。手動パイプラインが代替として機能し、本セッションでも再現性を確認） |

# セッション13追記（2026-11-19 朝）— 複数路線化（空港特急線の追加）

第2路線の追加と InfraManager の複数路線対応を、ビルド・専用サーバー・実クライアント（既存ワールド「New World」）で検証した。検証ドライバは `java/client-test/drive13.sh`、クライアントログは `java/client-test/world-line2.log`（時刻は UTC、JST = UTC+9）。セッション開始時に VM 再起動で JDK・xdotool が消失していたため再導入し、JDK は `~/tools/jdk21`（Temurin 21.0.13.1）を使用した。

## ビルド・回帰 ✅

- **再ビルド**: `java/manual-build.sh` で javac OK（**36クラス**、従来34から +2 = `RouteNetwork$StopSpec` と `InfraManager$LineOps`）、JAR **97,786 bytes**。MD5 `080453bc72cf6ef3b47fa07a5bd939c8` を build/libs・server-test/mods・client-test/run/mods の3か所で一致確認。
- **専用サーバー回帰（Run 3相当、`run-server-test3.py`）**: `[UT]` 初期化・定義7件・`ut list`/`ut help`・正常停止 rc=0 **合格**（最終 JAR で再実施し再合格）。
- **コンソールからの `/ut infra status`**（変種ドライバ `run-server-test-line2.py`、ログ `server-test-line2.log`）: 「Network: 2 lines」配下に環状線（253.0 m、信号5、3駅のボード行に路線名ヘッダー）と特急線（243.2 m、信号5、Central/Airport のボード行）が路線別に出力されることを確認。列車のない状態では全信号 GREEN、ボードはダイヤ行のみ（(live) なし）で従来どおり。

## ワールド内検証 ✅

- **旧セーブ移行（v1→v2）**: 本セッション開始前のワールドセーブは形式 v1（routeId なし）。新 JAR で参加すると、アンカー (0.5, 111.5, 0.5) と環状線の自動運転（車両 e3d60ff9）がコマンド再発行なしで復元され、走行を継続した（参加直後の status で arc 207.1・11.1 m/s、信号3 RED（block occupied）・信号2 YELLOW、ボード全行 (live)）。routeId のないエントリが環状線へ復元される移行規則どおり。
- **特急線の自動運転割り当て**: 特急線の中間地点（ワールド座標 (120.5, 114, −15.5)）へテレポートし `/ut spawn commuter_train_front` → 「Spawned ut:commuter_train_front as data object dbcb6dfb… (no entity created)」。続けて `/ut infra auto` → **「Autopilot ON (Airport Express Line): heading to Airport Station」** と、最も近い路線である特急線へ正しく割り当てられた。
- **両路線の同時運行**: 約40秒後の status で、環状線（arc 202.4、Airport へ走行中、信号3 RED・信号2 YELLOW）と特急線（arc 23.5、Central へ走行中、信号0 RED）が独立に連動。特急の Central ボード実況「列車接近中 約24m」は実位置 arc 23.5 m と一致。特急の発車行は両駅とも (live) に切り替わった。
- **統合ボード（Central）の実画面**: `screenshots/line2-02b-central-board.png` で以下が判読できた: ヘッダー「Central Station」、環状線セクション（路線名・「for Airport Station 23 min (live)」・実況「列車接近中 約125m」）、特急線セクション（路線名・「for Airport Station 63 min (live)」・実況「運行中」）、乗換案内（水色行）「Airport 行き次発は Loop Line (23 min)」。live 予測の実値（環状線23分 < 特急63分）に基づき環状線が選ばれており、比較ロジックが実データで機能している。
- **統合ボード（Airport）の実画面**: `line2-04-airport-board.png` と拡大 `line2-04b-...-crop.png` で、両路線のセクション・(live) 行・末尾の乗換案内行の構成を確認。ただし信号柱がボード右部を遮っており、判読の明瞭さは Central に劣る。
- **特急列車の走行実画面**: `line2-03-express-train.png`（連写 `line2-03b-08.png` の複製）で、北側の特急線路上を走る通勤電車（点灯した車内・青帯）を近接撮影。`line2-03-5-express.png` 等の連写でも走行を確認。
- **永続化（v2）の実ファイル確認**: 両路線の自動運転を有効にした状態で `/save-all flush` し、`run/saves/New World/data/ultimate_transportation_infra.dat`（gzip 304 bytes、展開 410 bytes）を検査: `format` キーと **routeId 付きエントリ2件（ut:loop_line ×1、ut:airport_express ×1）** を確認。
- **復元（v2）の実確認**: タイトルへ戻って再参加し、コマンド再発行なしで両路線の自動運転が復元された（status に両車両の Autopilot 行）。`/ut list` で環状線列車 (35.1, 111.5, 12.0) を 10.4 m/s、特急列車 (104.2, 111.5, −15.5) を 12.0 m/s で走行中と確認（z 座標の符号で両線の走行位置が裏付けられる）。

## エンティティ監査 — 再実施16

- 全ソース＋新規ドライバ（`drive13.sh`、`run-server-test-line2.py`）を再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施16）。実行時もスポーン時に「(no entity created)」が表示された。

## 未検証・正直な記録（セッション13）

| 項目 | 状態 |
|---|---|
| Harbor ボード（路線名ヘッダー付き）の近接実画面 | **未撮影**（status 出力では4行構成を確認。描画レイアウトは Central/Airport の実画面で裏付け済み） |
| Airport 統合ボードの無遮蔽での判読 | **部分的**（信号柱の遮蔽あり。構成と (live) 行は拡大画像で確認） |
| Bedrock / Rust への第2路線の反映 | **未実施**（共通 JSON には注記付きで収録。両環境の路線は環状線のみのまま） |
| 検証中の環境事象 | フォーカス喪失でゲームメニューが開きシングルプレイがポーズし、コマンドが不達になる事象が2回発生（メニューを閉じて復帰。MOD の不具合ではない） |

## セッション14: 駅構造物の実体化（2026-11-19）

### ビルドと専用サーバー回帰
- `java/manual-build.sh` で再ビルド: javac OK、**43クラス**、JAR **113,731 bytes**、MD5 `f139dbe390d458185a8d1145eb812ecb`（build/libs、server-test/mods、client-test/run/mods の3か所一致）。
- 専用サーバー回帰（Run 3相当、`run-server-test3.py`）: 初期化・定義7件・`ut list`/`ut help` 応答・正常停止 rc=0 で合格。help 出力に `/ut infra build <central|harbor|airport|all>` と `/ut infra clear <...>` の説明行が含まれることをログで確認。

### ワールド内検証（既存ワールド「New World」、アンカー (0.5, 111.5, 0.5) 復元済み）
- **建築（全駅）**: `/ut infra build all` のフィードバック: Central（環状）243/399、Harbor 198/323、Airport（環状）299/399、Central（特急）186/397、Airport（特急）228/397、合計 **1,154 ブロック配置**、「Station name sign text set」「Platform doors are live at built stations」。計画セル数より配置数が少ないのは、既存ブロックのあるセル（地形保護でスキップ）と、共有駅で両路線のプランが重なるセル（先に置かれた側が一致するため後発はスキップ）のため。
- **status 表示**: `/ut infra status` の先頭に「Built stations: Central Station (Loop Line), Harbor Station (Loop Line), Airport Station (Loop Line), Central Station (Express Line), Airport Station (Express Line)」と5面すべてが並んだ。建築前は「Built stations: none」だったことも同セッションで確認。
- **Harbor の構造物**: `station-01-harbor-wide.png`（駅全景と列車）、連写 `burst-station/h-*.png` でホーム面（石レンガ）、縁の黄色安全線帯、石レンガの柱、オーク階段ベンチを確認。屋根スラブは `station-02b-harbor-sign.png` / `station-02c-harbor-sign.png` でホーム上方に広がる天井として確認。
- **駅名看板**: Harbor の看板を近接撮影（`station-02c-harbor-sign.png` と拡大、 `station-03-harbor-sign-text.png`）。オーク看板に「Harbor」「Station」の文字が設定されていることを確認（拡大画像で "…ation" の判読、ガラス越しの反転像で "…rbor / Station" を確認）。
- **ホームドア連動（Harbor）**: 連写20枚（約2秒間隔）で、自動運転列車の停車中にホームドアのパネルが両側へスライドして開口している状態（`station-10-harbor-doors-open.png` = h-03。列車ドアの開口部と位置が合っている）、列車不在時にパネルが閉じて連続したガラス面になっている状態（`station-11-harbor-doors-closed.png` = h-10）を確認。列車が閉塞に入っている間は手前の信号が赤（`station-12-harbor-train-signal-red.png` = h-02）。
- **Central（共有駅）**: `station-04b-central-wide.png`（両路線分の屋根・柱・ホームドア列と停車中の列車）、`station-05-central-topdown.png`（真上から見た駅の平面構成）で、環状線・特急線の両ホームが生成されていることを確認。ホームドアは列車在線時（`station-13-central-train-at-platform.png`）と列車不在時の閉状態（`station-14-central-doors-closed.png`）を撮影。**停車中に開いている瞬間の近接撮影は未達**（連動判定は路線ごとに行う同一コードで、Harbor で開閉両状態を検証済み）。
- **冪等性**: 建築済み Harbor で `/ut infra build harbor` を再実行 → 「0 blocks placed of 323 planned」。二重配置なし。
- **除去と復旧（Airport）**: `/ut infra clear airport` → 「Airport Station (Loop Line): 290 blocks removed; Airport Station (Express Line): 227 blocks removed. Total removed: 517」。実画面でも構造物が消え平坦な地面に戻ったことを確認（`station-06-airport-before-clear.png` → `station-07-airport-after-clear.png`）。続けて clear を再実行すると 0 件（冪等）。`/ut infra build airport` で 527 ブロック（環状 299＋特急 228）を再配置して復旧（`station-08-airport-rebuilt.png`）。clear の除去数が build の配置数と完全一致しないのは、両路線プランの重なりセルと、clear 後に地形側の状態が変わったセルのため（各コマンドはその時点のプラン一致分だけを数える仕様どおり）。

## エンティティ監査 — 再実施17

- 全ソース＋新規ドライバ（`drive14.sh`）を再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施17）。駅構造物はブロック設置のみ、ホームドアは独自描画パネルのみで、エンティティ生成・登録は一切なし。新規出現の `SignBlockEntity` は看板の文字保持用ブロックエンティティ（スポーンするエンティティではない）であることを監査に明記した。

## 未検証・正直な記録（セッション14）

| 項目 | 状態 |
|---|---|
| Central ホームドアの「停車中に開」近接撮影 | **未達**（在線時・不在時閉は撮影済み。開閉連動は Harbor で検証済みの同一コード経路） |
| 建築済み駅の再起動後復元 | **未再確認**（保存は実施。復元は InfraPersistentState の形式 v2 追加キーで実装） |
| ホームドアの物理的な当たり判定 | **なし**（描画パネル方式のため。乗降の妨げにはならない） |
| 検証中の環境事象 | `/gamemode spectator` のフィードバックがログに現れず cmd3 の判定が失敗したが、HUD 非表示と tp 位置の保持からスペクテイター状態であることを実挙動で確認した（MOD の不具合ではない） |

## セッション15: 道路車両の地形追従＋簡易衝突（2026-11-19）

### ビルドと専用サーバー回帰
- `java/manual-build.sh` で再ビルド: javac OK、**44クラス**、JAR **117,045 bytes**、MD5 `020f0f6187b142f6d27f8bfd63221ad3`（build/libs、server-test/mods、client-test/run/mods の3か所一致）。
- 専用サーバー回帰（Run 3相当、`run-server-test3.py`）: 起動32秒・初期化・定義7件・`ut list`/`ut help` 応答・正常停止 rc=0 で合格。

### 検証コース（/fill で建設、ワールド「New World」）
- 浮島パッド2レーン（各 11×200 m、上面 y=101）: レーン1（x 395〜405）は z=20〜34 に +1×5段の階段状上り坂、z=35〜45 が高台（上面106）、z=46〜60 が下り坂。レーン2（x 415〜425）は全平地。
- チャンク未ロードのため最初の /fill 群は「That position is not loaded」で全滅し、プレイヤーを現地へテレポートしてから区間ごとに再実行して建設した（MOD の不具合ではない）。

### ワールド内検証
- **平地走行の再確認（車、レーン2）**: スポーン（z≈1.5）→ 約220 m 走行。パッド上は上面 y=101 に追従し、パッド端（z=190）から落下して自然地形（y=70.0）に着地、そのまま走行を継続した。`/ut stop` で 0.0 m/s（`terrain-02-flat-driving.png` は走行中の運転席視点）。従来の平地走行＋stop の挙動が新ビルドでも維持されている。
- **登坂・下坂（車、レーン1）**: z=5 から発進し、+5ブロックの階段坂→高台→下り坂を通過して平地 z=90.3 で停止、y は **101.0** に復帰（登れなければ最初の段差で停止するか、y が 101 のまま空中を進むはず）。
- **坂途中での停車と pitch（車）**: 下り坂の途中で停止し、中心 **(400.5, 103.5, 53.1)**。前方サンプル（z=54.9→上面103）と後方サンプル（z=51.3→上面104）の平均 103.5 と完全一致。降車後に横から撮影し、車体が下り坂に沿って前下がりに傾いていることを確認（`terrain-03-car-on-slope.png`）。
- **坂途中での停車と pitch（バス）**: 同じ下り坂で中心 **(400.5, 103.0, 54.8)**。前後平均は 102.5 だが中心サンプル（上面103）が高く、クレスト保護の max が効いて 103.0 になった（設計どおり）。車体が坂に沿って傾くことを実画面で確認（`terrain-04-bus-on-slope.png`）。その後発進して下り切り、平地 z=112.0 で **y=101.0** に復帰。
- **壁での停止（バス）**: レーンを横切る2ブロックの壁（z=130、上面103）へ全開で接近。中心 **z=124.0**（前面 129.5、壁面まで 0.5 m）で停止し、スロットルを8秒保持しても前進しなかった（`terrain-05-bus-at-wall.png`）。
- **車両同士の停止（車→停車中バス）**: 全開で接近し、中心間 **7.6 m**（＝(4.4+11)/2 − 許容貫入0.1 のボックス接触閾値）で停止。車の前面（174.4）とバス後面（174.3）は 0.1 m 分だけボックスが重なる計算で、実画面ではバンパー同士が接した状態に見え、すり抜けは発生しなかった（`terrain-06-car-behind-bus.png`）。
- **水での停止（車）**: レーンを横切る水の列（z=182）へ全開で接近し、中心 **z=179.7**（前面 181.9、水まで 0.1 m）で停止。水を路面と誤認して進入することはなかった（`terrain-07-car-at-water.png`）。
- **他カテゴリへの非干渉**: 検証中、自動運転列車は両路線で運行を継続（status/list で 12.0 m/s 等を複数回観測）。旧セッションの駐車車両（city_bus (−8.5, 68.0, 45.5)、city_car (−8.5, 68.0, 334.2)）、飛行機（y=77.0）、フェリー（y=59.0）の位置・y は全リストで不変だった。

## エンティティ監査 — 再実施18

- 全ソース＋新規ドライバ（`drive15.sh`）を再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施18）。実行時もスポーンのたびに「(no entity created)」が表示された。

## 未検証・正直な記録（セッション15）

| 項目 | 状態 |
|---|---|
| 側面衝突・プレイヤーとの衝突 | **対象外**（判定は進行方向の壁と車両ボックスの重なりのみ） |
| 路面上の浅い水たまり | 水面として検出され停止する（簡易仕様として記録） |
| 頭上2 m 以内の低い構造物の下の通過 | 走査開始高さの都合で壁扱いになる場合がある（未検証） |
| pitch 描画の他カテゴリ適用 | 道路のみ有効化。飛行機・フェリーの pitch 描画は従来どおり未適用 |
| 検証中の環境事象 | /fill の初回群がチャンク未ロードで失敗（現地テレポート後に再実行して建設）。スポーン書式は名前空間なし（`city_car`）が正しく、`ut:city_car` は引数エラーになることを再確認 |

## セッション16: 同一路線の複数列車同時運行（2026-11-19）

### ビルドと専用サーバー回帰
- `java/manual-build.sh` で再ビルド: javac OK、**46クラス**（セッション15の44から +2: 内部レコード Span と Constraint）、JAR **123,477 bytes**、MD5 `8a0acb1d48484c2c823924a259581e1c`（build/libs、server-test/mods、client-test/run/mods の3か所一致）。
- 専用サーバー回帰（Run 3相当、`run-server-test3.py`）: 起動32秒・`[UT]` 初期化・定義7件・`ut list`/`ut help` 応答・正常停止 rc=0 で合格。help に複数列車対応の説明が載ることを確認。
- 補足: ワールド内検証は同一ソースの先行ビルド（123,467 bytes）で実施した。検証終盤の VM 再起動で消失した `/tmp/utbuild` を再生成するため最終ビルドを再実行したところ、コードは同一（javac OK・46クラス）だがパッケージングの差で 123,477 bytes となった。この最終成果物を3か所に配置し、上の数値はそちらに合わせた。

### 実装（Java `InfraManager`、自動運転の競合回避）
- **複数列車の有効化**: `/ut infra auto` は従来どおり車両ごとのトグルで、同一路線への2本目以降は「train N on this line (block spacing and yielding are automatic)」と表示する。路線ごとの自動運転列車は上限なく保持される（検証は2本）。
- **閉塞＋間隔保持（ハードな安全制約）**: 毎 tick、路線上の全列車（編成単位）を弧長区間（span）化し、各自動運転列車に (a) 自編成を除く占有で計算した次閉塞の現示（赤=閉塞境界で停止、黄=6 m/s 制限）と (b) 先行列車の近端から MIN_GAP 3 m 手前、の2つの上限を課す。速度は制動曲線（1.2 m/s²）で上限へ寄せ、最終位置は上限でハードクランプするため、追突・すり抜けは構造的に起きない。共有駅（Central/Airport）では他路線の列車も駅ゾーン内の障害物として span に含める。
- **発車ガード**: 停車中の列車は、次駅までの区間に自列車と対向する列車がいる間、また目標駅が終端駅で他列車が停車中の間は発車を保持する。目標駅に停車中の列車自体は数えない（到着は間隔保持で処理）。
- **退避と譲り（デッドロック回避）**: 対向競合で10秒停止が続いた列車は手前の駅へ退避し、その駅で譲り停車（yield）して、競合相手の通過・折り返し・後続化を待って再開する。駅で発車保持が10秒続いた場合も同様に退避する。同方向の先行列車への追従（駅停車中の追い付き）は通常運行として退避しないが、その先行列車が終端駅に停車中（折り返して向かってくるしかない）場合は退避する。
- **発車ボード予測**: 既存の `predictDepartureS` が路線の全自動運転列車を走査して最小値を取る実装のため、複数列車では最も早い列車の予測が (live) 行になる（後述のとおり実地でも確認）。
- **永続化**: インフラ保存形式を v3 に拡張（退避/譲り状態を追加）。v1/v2 のエントリは欠損キーのデフォルト値で読み込まれ移行する（後述のとおり v2 セーブでの復元を実地確認）。

### ワールド内検証（ワールド「New World」、検証ドライバ `java/client-test/drive16.sh`、ログ `world-multitrain.log`）
- **移行と復元**: セッション15時点の v2 形式セーブを新ビルドで読み込み、両路線の自動運転（環状線1本・特急線1本）がコマンド再発行なしで復元・走行継続した。駅構造物（全5面）も維持。
- **2本目の投入**: 環状線 Central 付近に通勤電車をスポーンし `/ut infra auto` で有効化。「Autopilot ON (Central Loop Line): heading to Harbor Station — train 2 on this line」を確認。特急線は無変更で運行継続。
- **追い付き→停止（間隔保持）**: Harbor に停車中の先行列車 T1 へ後続 T2 が接近し、**T1 の後端から約3.3 m 手前（arc 103.2、先行列車中心 126.5）で速度 0.0 に停止**した（MIN_GAP 3 m の設計どおり）。この間、信号は占有閉塞が両方とも RED（[60,120) と [120,180)）で実位置と一致。T1 は対向する T2 が区間にいるため発車ガードで Harbor に保持された。
- **再発車**: 状況が変わるたびに停止中の列車が自動で再発車することを複数回確認（T2 は退避→譲り→再開→Harbor 停車、T1 は退避→Airport 到着などを status 出力で追跡）。全観察を通じて2本の span が重なったことはなく（中心間距離は最小でも約23 m＝車両長20 m＋間隔約3 m）、追突・すり抜けは発生しなかった。
- **対向競合と退避**: Central〜Harbor・Harbor〜Airport の両区間で対向停止→退避（status に "retreating to 〜 Station" を複数回確認）→譲り停車→再開の一連が動作した。スクリーンショット: `multitrain-01-follower-stopped.png`（夜間、Harbor 付近で停止した後続列車と駅）、`multitrain-02-harbor-day.png`（Harbor に停車中の列車と駅構造物）、`multitrain-03-two-trains.png`（Harbor の列車）。
- **検証中に発見した不具合1件（発車ガードのデッドロック）を修正・再検証**: Harbor に T2、Airport に T1 が停車した際、T1 の発車ガードが「目標駅 Harbor に停車中の T2」を区間内の対向列車として数え、T2 の発車ガード（終端駅 Airport に T1 が停車中）と互いに保持し合って両列車が停止し続けた。修正は (1) 目標駅に停車中の列車を区間内対向として数えない、(2) 駅で発車保持が続いた列車自体が手前の駅へ退避して譲る、(3) 終端駅に停車中の先行列車への追従停止は退避対象とする、の3点。再ビルド（JAR 123,477 bytes）後に同じワールドへ再参加するとデッドロック状態（両列車とも停車中）から自動で運行が再開し、その後も退避⇄再開を繰り返しながら両列車が運行を継続した（status で複数回確認）。あわせて v3 形式セーブ（1回目のビルドで保存）から3本の自動運転（環状線2本＋特急線1本）が復元されることもこの再参加で確認した。
- **発車ボード（複数列車の予測）**: status のボード行で、環状線の (live) 行が2本のうち早い方の予測になっていることを確認（例: Harbor の Airport 行きが T2 の発車を反映して "due (live)"）。Central の統合ボード（両路線＋乗換案内）も維持。ボード実画面の近接撮影は本セッションでは画角が合わず未取得（表示内容は status 出力で確認）。
- **他機能への非干渉**: 特急線の自動運転は検証中ずっと運行を継続（status で毎回確認）。駅構造物・ホームドア連動の判定仕様（対象駅・対象路線の列車で判定）は変更していない。検証の終盤に VM が再起動し、クライアントと xdotool が消失した（セッション6等でも起きた既知の環境特性）。復旧（ツールの再導入と /tmp/utbuild 再生成）後に再参加して最終状態を再確認した: 環状線2本＋特急線1本の自動運転が v3 セーブから復元され運行中で、駅構造物も維持されていた。道路車両の簡易回帰もこの再参加で実施した（未検証表を参照）。

## エンティティ監査 — 再実施19

- セッション16で変更した Java ソース（InfraManager / UtCommands）と新規ドライバ（drive16.sh）を含む全ソースを再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施19）。スポーン時も「(no entity created)」表示を確認。複数列車の競合回避はすべて弧長計算とデータ上の状態遷移のみで実装されている。

## 未検証・正直な記録（セッション16）

| 項目 | 状態 |
|---|---|
| 3本以上の同一路線同時運行 | 実装は列車数に依存しない作りだが、実地検証は2本まで |
| 黄色現示での 6 m/s 制限の実測 | 現示そのものは status で複数回確認したが、制限速度で走行する瞬間の速度実測は未取得（赤での停止と間隔保持は実測済み） |
| 譲り停車中の列車のドア開でのホームドア連動 | ホームドア判定は従来仕様のまま（停車＋ドア開の列車で開）。譲り停車でもドアは開くため連動はするはずだが、その瞬間の近接撮影は未取得 |
| 退避⇄再開の繰り返し（ダンス）の長期的挙動 | 単線往復路線のため2本は順序を入れ替えられず、退避と追従を繰り返す運行になる。検証時間内は恒常的な停止（デッドロック再発）はなく運行が継続したが、長時間（数時間単位）の安定性は未検証 |
| プレイヤー運転列車と自動運転列車の競合 | プレイヤー運転列車は障害物として停止対象になる（退避はしない仕様）。実地では未実施 |
| 道路車両の走行再確認 | 復旧後に駐車中の city_car へ乗車して実施: 走行入力で地形へ着地（y 68.0→65.0、地形追従が有効）し約1.5 m 前進した後、登れない地形の手前で停止（セッション15の衝突仕様どおり）。`/ut stop` で 0.0 m/s、`/ut leave` も正常。平地コースでの走行そのものはセッション15の検証結果が有効で、道路物理のコードは本セッション無変更 |

## セッション17: 新車種の追加（貨物トラック）（2026-11-19）

### 実装
- **定義**: 8車種目 `ut:freight_truck`（Freight Truck）を共通データ（`common/vehicle-definitions.json`）と Java `VehicleDefinition.builtins()` に追加。道路カテゴリ、最高速度 19.4 m/s（バス 22.2 より低速）、加速 1.2（バス 1.8 より緩やか）、ブレーキ 3.5、全長 7.6 m × 全幅 2.5 m × 全高 3.2 m（車より大きくバスより長い）、ディーゼル、座席は運転席（+0.55, 0.95, 2.95）＋助手席（−0.55, 0.95, 2.95）の2席。
- **モデル**: `VehicleRenderer.drawRoad` に振り分けを追加し、専用描画 `drawTruck` を新設。キャブオーバー型キャブ（平面な前面、分割フロントガラス、ヘッダーのマーカーランプ、サンバイザー、ミラー、乗降ステップ）＋箱荷台（側面ストライプ、後面の両開きドア表現＋ロックロッド、テールランプ）、燃料タンク、サイドガード、前1軸＋後タンデム2軸の車輪。キャブドアは両側面にスライド式（既存の doorOpen 同期で開閉アニメーション）。内装 `drawTruckInterior` はダッシュボード（計器アクセント＋中央ディスプレイ）、ステアリングコラム＋ホイール、センターコンソール＋シフトレバー、2座席（背面＋ヘッドレスト）、ヘッドライナー＋ドームライトを、車・バスと同水準の部品構成で実装。
- 物理・同期・保存形式は無変更。道路カテゴリのため、セッション15の地形追従と簡易衝突はそのまま適用される。

### ビルドと専用サーバー回帰
- `java/manual-build.sh` で再ビルド: javac OK、**46クラス**（新規ファイルなし、既存2ファイルへの追加のみ）、JAR **125,131 bytes**、MD5 `d1fe383b4b9681f6bf7fd4880c49faf9`（build/libs、server-test/mods、client-test/run/mods の3か所一致）。
- 専用サーバー回帰（Run 3相当、`run-server-test3.py`）: 起動・初期化・**定義8件**（"8 definitions loaded"）・`ut list`/`ut help` 応答・正常停止 rc=0 で合格。

### ワールド内検証（ワールド「New World」、検証ドライバ `java/client-test/drive17.sh`、ログ `world-truck.log`）
- **スポーンと外観**: セッション15の検証コース（レーン1）で `/ut spawn freight_truck` →「Spawned ut:freight_truck as data object … (no entity created)」。側面・前面・後面を実画面確認（`truck-02-side.png` / `truck-03-front.png` / `truck-04-rear.png`）: オレンジのキャブ＋白い箱荷台、タンデム後輪、荷台後面ドアの継ぎ目とロックロッドまで描画されている。
- **乗車とG画面**: `/ut board`（seat 0）→ G画面に車種 `ut:freight_truck`、位置 (400.5, 101.0, 8.5)、ドア/ライト状態が表示されることを確認（`truck-06-gscreen.png`）。ドア開閉ボタンで「ドア: 開」になり、側面でドアパネルが後方へスライドして開口部ができることを実画面確認（`truck-10-side-night.png`）。ライトボタンで「ライト: ON」になり、夜間に前面のグロー（半透明の発光スラブ）と明るいヘッドライトを実画面確認（`truck-11-gscreen-light-on.png` / `truck-12-front-glow.png`）。なお検証中、G画面の状態表示がサーバー遅延（"Can't keep up"）で数秒遅れて更新される場面があり、クリック直後の表示だけで判断せず、十分待ってから再撮影して確定させた。
- **内装**: 運転席視点（`truck-05-driver.png`）と、スペクテーターでのキャブ内カメラ（`truck-18-cabin.png` / `truck-19-cabin.png`）で、ダッシュボード・ステアリングホイール・座席・ヘッドライナーを確認。
- **平地走行と坂コース（車両1台目）**: レーン1を W 7秒で走行し、+5ブロックの階段坂→高台→下り坂を越えて z=70.7（y=101.0 に復帰、速度 8.2 m/s）まで到達。地形追従なしでは最初の段差で停止するか空中を直進するため、登坂・下坂できたこと自体が追従の証拠。その後も惰行を続け、`/ut stop` で 0.0 m/s になることを確認（最終停止位置 z=185.9。list と stop のコマンド発行に要した約10秒の間も 8 m/s 級で惰行していたため停止位置は遠くなった。stop 後の再加速はなく、ブレーキ保持は機能した）。
- **坂上での接地と pitch（車両2台目）**: 階段坂の途中（z=29.5）にスポーンすると、地形に沿って **y=105.0** に接地し、車体が前上がりに傾くことを側面から実画面確認（`truck-15-on-slope.png`）。
- **登坂→下坂→壁での停止（車両2台目）**: 坂の途中から発進し、高台・下り坂を越えて平地へ復帰、そのまま2ブロック壁（z=130、検証用に /fill で新設）へ接近。中心 **z=125.8**（前面 129.6、壁まで 0.4 m）で停止。さらに W を4秒保持しても中心 126.2（前面が壁面に接した位置）までしか進まず速度 0.0 を維持し、すり抜けは発生しなかった（`truck-17-at-wall.png`）。
- **後片付け**: 検証用トラック2台は除去し、壁は /fill で除去してレーンをセッション15時点の状態へ復旧。時刻は昼に戻した。自動運転列車は検証中も運行を継続（list で複数回確認）。

## エンティティ監査 — 再実施20

- セッション17で変更した Java ソース（VehicleDefinition / VehicleRenderer）と共通 JSON、新規ドライバ（drive17.sh）を含む全ソースを再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施20）。スポーン時も「(no entity created)」表示を確認。

## 未検証・正直な記録（セッション17）

| 項目 | 状態 |
|---|---|
| Bedrock / Horizon への貨物トラック反映 | **未実施**（本セッションは Java＋共通データまで。追随アップデートで実施予定） |
| 助手席への乗車 | 座席定義は2席目として実装済みだが、実地では運転席（seat 0）のみ使用。既存車種と同じ空席順割り当ての仕組みに乗る |
| 荷台内部 | 箱荷台は閉じた外観のみで、荷台内部の描画や積荷の概念はない（仕様として記録） |
| 後面ドアの開閉 | 荷台後面ドアは外観表現のみで開閉しない（開閉するのはキャブドアのみ） |
| `/ut stop` の停止距離 | コマンド発行の間隔の間に惰行した分を含め、走行開始から最終停止（z=185.9）まで進んだ。ブレーキ保持と 0.0 m/s 到達は確認済みだが、stop 単独の制動距離は切り分けて計測していない |

## セッション18: 駅の旅客案内の拡充（接近表示・遅延表示）（2026-11-19）

### 実装（Java版 `InfraManager` のみ。同期形式・クライアント描画は無変更）
- **遅延の計測**: `Auto` に `delayS`（実秒）と `departHeld` を追加。自動運転ループ内で、(a) 発車ガードに保持されている停車時間、(b) 譲り（yielding）の待ち時間、(c) 退避（retreating）の走行時間、(d) 閉塞／先行列車による競合停止（stoppedByConflict）の時間を毎 tick 加算する。駅停車そのもの（通常の dwell）と、黄現示での減速・先行列車への追従ブレーキは数えない。**終端駅に到着するとリセット**され、次の運行は定時として始まる。実行時専用で永続化しない（復元された列車は遅延0から）。
- **遅延表示**: (live) 行の予測を担う列車（最も早い予測の列車）の `delayS` をサービス時計分（実秒×72÷60、1分未満切り捨て）に換算し、1分以上なら行末に「 遅延 +N min」を付記。時刻表フォールバック行（自動運転が担わない方向）には付けない。`/ut infra status` のボード行（同一の boardSection を使用）と自動運転行にも同じ遅延が出る。
- **ETA と遅延の関係（設計判断）**: (live) の分数は従来どおり「現状態からの妨げなし前進シミュレーション」による物理予測のままとし、蓄積遅延は加算しない。遅れは列車の現在位置・状態に既に反映されており、加算すると二重計上になる（検証初期の実装で加算したところ、接近中の列車の到着 ETA が膨らんで接近表示が出にくくなる実害を確認し、この形に改めた）。時刻表との比較による遅延定義は、実列車の運行周期とダイヤ間隔が一致しない本システムでは意味を持たないため採用せず、「妨げのない単独運行に対して実際に失った時間」を遅延として表示する。
- **接近表示**: `simulateArrival`（到着版の前進シミュレーション）と `predictArrivalS` を新設。`liveStatus` は、停車中判定の次に「最も早い自動運転列車の到着 ETA ≤ 10 実秒」で「まもなく到着します」を返す。それより手前は従来の距離ベース「列車接近中 約Nm」（150 m 以内）を維持し、プレイヤー運転列車（到着予測なし）も従来どおり距離ベースで拾う。複数列車時は最も早い到着が対象。

### ビルドと専用サーバー回帰
- `java/manual-build.sh` で再ビルド: javac OK、**46クラス**、JAR **126,103 bytes**、MD5 `c560f00a43a1ce6cd5f46d8f2b4a8121`（build/libs、server-test/mods、client-test/run/mods の3か所一致）。
- 専用サーバー回帰（Run 3相当、`run-server-test3.py`）: 起動・初期化・定義8件・`ut list`/`ut help` 応答・正常停止 rc=0 で合格。

### ワールド内検証（ワールド「New World」、検証ドライバ `java/client-test/drive18.sh`、ログ `world-guidance.log`、スクリーンショット `screenshots/guidance-*.png`、連写原本 `java/client-test/burst-guidance/`）
- **接近表示（実画面）**: Harbor ボード前で約110秒・50枚の連写を取得。ステータス行が「停車中」→列車の接近に伴い「まもなく到着します」（列車が画面左から進入）→到着後に「停車中」へ遷移する一連を確認（代表フレーム `guidance-07-harbor-approach.png`＝連写 b-25、`guidance-13-harbor-arrived.png`＝同 b-30）。status 出力でも、特急線 Central ボードに「まもなく到着します」が2回出現し、いずれも特急列車が Central へ接近中（arc 106.7・12.0 m/s → ETA 約9秒、arc 28.1・11.8 m/s → ETA 約2秒）で予測と整合した。
- **遅延表示（自然発生分、実画面）**: 2本運行の退避・譲りにより、Harbor ボードに「遅延 +3 min / +26 min」（`guidance-01`）、「+43 min / +25 min」（`guidance-04`）が描画されることを確認。定時運行の特急の行には遅延が付かないことも status で確認。
- **遅延表示（意図的に作成）**: Harbor に停車中の環状線列車の自動運転を `/ut infra auto` で OFF にして駐車させ、後続の自動運転列車を意図的に塞いだ。後続列車は Harbor 手前（arc 190.3）で停止し続け、その遅延が全駅のボード行と status に表示された。実測: 遅延 **+49 min → +105 min**（約75実秒の保持で +56 分増加。保持時間×1.2（サービス分換算）と一致）。この間の Harbor ボード実画面も取得（`guidance-08-harbor-board-delay49.png`、+49 min 時点）。その後、駐車列車の自動運転を再 ON にして運行が再開することも確認した。
- **遅延のリセット**: 上記の後続列車は、復旧後に Airport（終端駅）へ到着した時点で遅延が +105 min から 0 に戻り、Airport での譲りで新たに +10 min が付いた状態を status で確認（運行単位のリセット仕様どおり）。
- **既存表示の非破壊**: (live) 行のカウントダウンが連写内で減少し続けること（45→25 min 等）、Central 統合ボード下部に特急セクションと乗換案内行（「乗換案内: Airport 行き次発は …」）が描画されること（`guidance-10-central-close.png`）、信号現示・status の他項目が従来どおりであることを確認。
- **後片付け**: 検証用に変えた時刻は昼に戻し、ワールドを保存してタイトルへ戻り（「All dimensions are saved」をログで確認）、クライアント/Xvfb は停止済み。自動運転は環状線2本＋特急線1本が有効なまま保存（次回参加で自動復元）。

## エンティティ監査 — 再実施21

- セッション18で変更した Java ソース（`InfraManager`）と新規ドライバ（`drive18.sh`）を含む全ソースを再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施21）。接近・遅延表示はサーバー側のデータ計算と既存ペイロードの文字列行のみで、ワールド内にゲームオブジェクトを生成していない。

## 未検証・正直な記録（セッション18）

| 項目 | 状態 |
|---|---|
| Central 統合ボード全体の近接実画面 | ボードが駅構造物（セッション14）と通過列車に遮られ、全体の判読可能な近接撮影は未達。下部の特急セクションと乗換案内行は実画面で確認し、全行の内容は status 出力（ボードと同一の生成コード）で確認した。Harbor ボードは判読可能な実画面を取得済み |
| Airport 統合ボードの近接実画面 | 同様に柱に遮られ判読可能な近接撮影は未達（内容は status で確認） |
| 遅延の内訳の切り分け | 黄現示での減速や先行列車への追従ブレーキで失う時間は計測対象外（停止・保持・退避・譲りのみ）。その分、表示される遅延は実遅延の下限になる |
| 保持中の列車の (live) 分数 | ETA は現状態からの物理予測のため、発車保留中の列車でも分数は「due」まで進みうる。遅れの情報は遅延付記が担う（設計判断として記録） |
| プレイヤー運転列車の接近表示 | 到着予測の対象外で、従来の距離ベース表示のみ（仕様として記録） |
| 遅延の永続化 | delayS は実行時専用で、サーバー再起動・ワールド再参加で 0 に戻る（仕様として記録） |
| Bedrock / Horizon への反映 | 未実施（本セッションは Java 版のみ。追随アップデート側の担当） |

---

## 追随アップデート（Bedrock版）: Java 最終状態への追随（2026-11-19）

対象: `bedrock/behavior_packs/ut_bp/scripts/main.js`（31,325 → 45,725 bytes）、両 manifest（0.2.0 → 0.3.0、UUID 維持）、`bedrock/tests/logic-test.mjs`、`ultimate-transportation.mcaddon`。ゲーム実機は本環境に無いため、検証範囲は構文・ロジック実行・パッケージングまで（従来どおり）。

### 構文チェック
- `node --check bedrock/behavior_packs/ut_bp/scripts/main.js`: OK。
- 両 manifest は JSON として妥当で、バージョン配列が全て [0, 3, 0]、UUID が 0.2.0 時点から不変であることを確認。

### ロジック実行ハーネス（`bedrock/tests/logic-test.mjs`）: 全138チェック合格
従来の99チェック（定義パリティ7車種分、時刻表、路線幾何、信号、模擬運行、保存/復元）に加え、今回の変更で以下を追加・変更した。全て合格。

- [1] 定義パリティ: 件数チェックを共通データとの一致（8件）に変更。貨物トラック分の9チェック（性能値・座席数・動力・連結可否・パターン非空）が共通データ照合で自動追加され合格。
- [7] 貨物トラック: 道路カテゴリ、`cargo_box` パーツ、2座席（運転席＋助手席）、バスより低速（19.4 < 22.2）。
- [8] 空港特急線: 全長 243.17m（実測 243.169）、2駅、駅弧長 0 / 全長、間隔900秒・オフセット 0/240。ボードは t=0 で1行目「まもなく」、2行目「約15分後」。
- [9] フリートシミュレーション: ループ線は2本。t=160 で列車1が Harbor 停車（弧長 126.49m）、列車2は復路の閉塞3（180〜240m）内で間隔 75.9m のため遅延なし。t=550 の正面競合では間隔がちょうど 45m に解決され、優先側（列車1）は無遅延、保持側（列車2）は弧長 47.76m・遅延約53.4サービス秒。特急フリートは1本で t=100 の弧長 101.32m。ETA 計算は t=145 の列車が Harbor まで約5秒であることを確認。
- [10] 旅客案内: t=145 の Harbor ライブ状態が「まもなく到着します」。t=560 の Harbor ボード1行目に「遅延 +1 min」（保持された列車の遅延約73サービス秒が次発を担うため）、t=160 では遅延付記なし。ホームドアは Harbor t=160 で「開」、Central t=160 で「閉」。乗換案内は Central t=100 で特急（13分）を環状線（18分）より優先して提示、Airport t=100 でも特急（2分）を提示、Harbor（単一路線）では案内なし。
- 既存の [5] 信号チェック（t=160 で信号3=赤＋在線、信号2=黄、信号1=青）は、占有源が時刻表サービスからフリート位置に変わっても引き続き合格（フリート列車2が閉塞3にいて現示に影響しない配置のため）。

### パッケージング
- `.mcaddon` 再生成: **16,833 bytes、12エントリ**（構成は従来と同一: BP/RP の manifest、main.js、lang ファイル2件＋ディレクトリ7件）。`unzip -l` で内訳を確認。

### エンティティ監査（Bedrock 分）
- Bedrock 固有パターン（`spawnEntity` / `summon` / `.spawn(` / `spawnParticle`）で `bedrock/` 全体を grep: 一致は main.js 冒頭の禁止宣言コメント（「Nothing in this file calls spawnEntity」）1件のみで、**実コード一致 0 件**。フリート・ボード・ホームドア状態はいずれも純粋なデータ計算で、ワールド内にゲームオブジェクトを生成しない。

### 未検証・正直な記録（追随アップデート Bedrock）

| 項目 | 状態 |
|---|---|
| Bedrock 実機（PC/モバイル/コンソール）動作 | 未検証（従来どおり）。フォームの実表示・ブロック再配置の実挙動は未確認 |
| Realms 動作 | 未検証（従来どおり）。安定APIのみ使用する設計は維持 |
| 駅構造物の生成（Java セッション14） | 未移植（制限として明記）。ホームドアは状態表示のみの近似 |
| 道路の地形追従・簡易衝突（Java セッション15） | 未移植（制限として明記） |
| 複数列車の退避・譲り（Java セッション16） | 再現しない（その場保持のみ）。フリートは実車両と連動しないシミュレーション |
| 遅延表示の精度 | 決定的シミュレーション内の近似値。実運行の計測ではない |

---

## 追随アップデート（Horizon/Rust）— テスト記録（2026-11-19）

Java 版の最終状態（セッション13〜18）へ Horizon/Rust 版を追随させた分の検証。検証範囲は従来どおり `cargo build` / `cargo test` までで、**Horizon 実機での動作は未検証**。

### 環境
- VM 再起動で消失していた cargo を apt で再導入（cargo/rustc 1.75.0、従来と同一バージョン）。

### 結果
- `cargo build --workspace`: 成功（警告なし）。
- `cargo test --workspace`: **全65件合格**（ut-core 57＋ut-horizon-adapter 5＋ut-render 3）。追随前（セッション12時点）の38件から +27件。

### 新規テストの内容（抜粋）
- **路線**: `airport_express_geometry_matches_common_data` — 特急線の全長（約243.17 m、共通データの 243.2 m と 0.05 以内で一致）、駅アークと所要オフセット（0/240 秒）、北側（z≤0）を通り環状線と共有端点でのみ一致すること。
- **共通データパリティ**: `common_definitions_load_with_all_eight_vehicles` — 実ファイル `common/vehicle-definitions.json` から8車種をロードし、貨物トラックの性能・座席・パーツを固定。`common_routes_match_the_builtin_lines` — 実ファイル `common/routes-example.json` から構築した両路線が内蔵ファクトリと全長一致すること。
- **分離制御（traffic）**: span 生成（方向別の前後）、自編成を除く占有、後続列車が停車中の先行列車の 3 m 手前で止まる移動上限（間隔ルールが閉塞境界ルールより先に効くこと）、赤閉塞の境界停止と黄現示、制動曲線 `sqrt(2・1.2・(d−0.3))`、発車ガード（区間内の対向列車／終端駅の停車列車は保持、目標駅の停車列車は対向として数えない）。
- **自動運転**: 競合停止での遅延蓄積（10 実秒の保持＝サービス 12 分）と終端駅到着でのリセット、発車ガード保持と遅延、黄色キャップ 6 m/s、到着予測が実走行と 1 秒以内で一致すること、発車予測（方向別。終端駅の外向き発車は存在しないことも確認）。
- **発車ボード（signal）**: ETA 10 秒以内での「まもなく到着します」切替（停車中が優先すること、閾値ちょうども対象）、(live) 行の整形（`due (live)`、遅延付記）、サービス分換算。
- **道路（road）**: 目標高さ（前後平均＋クレスト保護。セッション15のバス実測 103.0 の再現）、pitch、壁判定（1.15 m 超）、追従レート、SAT 接触判定（車ーバス中心間 7.6 m 閾値＝セッション15実測）。
- **描画（ut-render）**: 貨物トラックの `cargo_box` パーツが Full LOD でのみ荷台位置に出ること。
- **アダプタ**: 2本の自動運転列車を環状線で 40 秒走らせ、編成間隔が一度も 3 m を切らないこと、後続が先行列車の後方で待機して遅延が付くこと、先行列車の発車後に後続が Harbor へ入ること。特急線では2路線併存時の帰属（最も近い路線）が正しく、特急列車が Airport 終端駅へ到着・停車すること。発車ボードは Central 停車中に「for Airport Station  7 min (live)」と「停車中」を返すこと。

### 未検証・正直な記録（追随アップデート Horizon）
| 項目 | 状態 |
|---|---|
| Horizon 実機での MOD ロード・描画・運転 | 未検証（開発VMに Horizon 本体なし。マニフェストのコミットピンもプレースホルダ） |
| 退避・譲り（Java セッション16） | 未移植。衝突はしないが、対向列車同士の保持デッドロックは解消されない場合がある |
| 道路の地形追従の実適用 | コア計算（road モジュール）のみ単体テスト済み。路面サンプリングと車両適用はホスト側バインディング待ちで未配線。水面の進入禁止も未移植 |
| 駅構造物・ホームドア（Java セッション14） | 未移植（コアにブロック配置の概念なし） |
| 3本以上の同時運行 | 実装は列車数に依存しないが、テストは2本まで |

---

# 最終回帰2（2026-11-19 朝）— 3環境の最終回帰と報告書の下書き最新化

新規開発は行っていない。最終成果物の状態で3環境の回帰を再実行し、`reports/FINAL-REPORT-DRAFT.md` を最終実績値へ更新した。検証ドライバは `java/client-test/drive-final2.sh`、クライアントログは `java/client-test/world-final2.log`（時刻は UTC、JST = UTC+9）。

## Java — 最終回帰2 ✅

- **再ビルド**: `java/manual-build.sh` で javac OK（**46クラス**）、JAR **126,103 bytes**（セッション18の最終 JAR と同サイズで再現）。新ビルドの MD5 は `780a08737efef6508d4f1d1eaa9f1ea5` で、セッション18の配備コピー（MD5 `c560f00a43a1ce6cd5f46d8f2b4a8121`、server-test/mods と client-test/run/mods に配置済み）とは異なるが、**展開して全ファイルのバイト比較を行い、内容が完全に同一**であることを確認した（差は zip エントリのタイムスタンプのみ。セッション12でも記録した既知の性質）。
- **専用サーバー回帰（Run 3相当、`run-server-test3.py`）**: 起動30秒・`[UT]` 初期化・**定義8件**ロード・`ut list` / `ut help` 応答・正常停止 rc=0 **合格**（ログ `server-test-run3.log` を本回分で更新）。Yggdrasil 公開鍵取得の SSL エラーは従来どおり環境のネットワーク権限起因で、MOD の初期化・コマンドには影響なし。
- **ワールド内スモーク確認**（既存ワールド「New World」、実クライアント）:
  - 参加直後の実画面で、Airport 駅の駅構造物（ホーム・屋根柱・ベンチ・安全線帯）、緑現示の信号、発車ボード、停車中の列車を確認（`screenshots/final2-02-joined.png`）。
  - `/ut list`: 既存車両12台が復元表示。**自動運転はコマンド再発行なしに両路線で継続運行**: 環状線2本（1dd68f02 が 6.0 m/s で Harbor へ走行、e3d60ff9 が Harbor 停車中）と特急線1本（dbcb6dfb が 12.0 m/s）。2回の list で各列車の位置が変化し、運行継続を追跡できた。
  - `/ut infra status`: アンカー (0.5, 111.5, 0.5) 復元、**建築済み駅は全5面**（Central/Harbor/Airport 環状線＋Central/Airport 特急線）が一覧に復元。信号は両路線とも RED / YELLOW / GREEN の現示。発車ボードは全行 `(live)` で、Harbor 行に「遅延 +4 min」、特急 Central 行に**「まもなく到着します」**（接近表示）を確認。セッション13〜18の機能（複数路線・駅構造物・複数列車・旅客案内）が最終ビルドでも一体で動作していることを裏付けた。
  - 車両スモーク: `/ut spawn city_car` → 「Spawned … as data object … (no entity created)」→ `/ut board`（seat 0）。1回目は Airport 駅構内にスポーンしたため、セッション15の壁判定が駅構造物（柱）を検知して発進しなかった（仕様どおりの衝突回避。運転席視点で柱とボードの「遅延 +13 min」表示を確認、`final2-03-car-blocked.png`）。開けたデッキ上へ移動して再スポーンし、W入力で**約52 m 走行**、デッキ端から地形へ落下して y 111 → 79.2 へ追従し、地形に接して停止した（地形追従の実挙動を再確認）。
  - `/ut stop` のフィードバック文（brake hold）と `/ut leave` のフィードバックを確認。検証車両2台は `/ut remove <uuid>` で削除し、一覧が元の12台に戻ったことを確認。
  - 備考: `/ut remove` は引数 `<uuid>` が必須（ヘルプ記載どおり）で、引数なしはコマンドエラーになる。本回は最初に引数なしで実行してエラーになったが、これは仕様どおりであり不具合ではない。
  - 終了時: 「Save and Quit to Title」でワールドを保存（ログに「All dimensions are saved」）し、クライアントと Xvfb を停止（Java プロセスなしを確認）。終了操作時に `pkill -f` が自シェルにも一致してシェルが落ちたが、保存完了後のため影響なし（セッション18と同じ既知の操作ミス。再発防止には PID 指定が有効）。

## Bedrock — 最終回帰2 ✅（実機/Realms は未検証のまま）

- `node --check bedrock/behavior_packs/ut_bp/scripts/main.js`: **OK**。
- ロジック実行ハーネス `bedrock/tests/logic-test.mjs`: **全138チェック合格**（ALL CHECKS PASSED）。
- `.mcaddon`（**16,833 bytes、12エントリ**）を展開し、収録5ファイル（BP/RP の manifest、main.js、両 lang）すべてが現行ソースと**バイト一致**することを確認。再生成は不要だった。

## Rust — 最終回帰2 ✅（Horizon 実機は未検証のまま）

- `cargo build --workspace`: **成功**（警告なし）。
- `cargo test --workspace`: **全65件合格**（ut-core 57＋ut-horizon-adapter 5＋ut-render 3、失敗0）。

## エンティティ監査 — 再実施22（最終回）

- 全ソース（セッション13〜18・追随アップデート分を含む）を再検査し、**実コード一致 0 件**（詳細は ENTITY-AUDIT.md 再実施22）。初回から最終回まで**全22回すべて 0 件**で監査を終了。実行時もスポーンのたびに「(no entity created)」が表示された。

## 未検証項目（最終回帰2時点・最終）

| 項目 | 状態 |
|---|---|
| グラフィカルな実クライアントでのマルチプレイ目視確認 | **未検証のまま**（同期機構はセッション8でプロトコルレベル実証済み。本環境ではユーザーが「Direct network protocols」を有効化すれば実施可能） |
| Bedrock 実機・Realms 動作 | **未検証のまま**（構文・ロジック実行・パッケージングまで検証済み） |
| Horizon 実機動作 | **未検証のまま**（cargo build/test まで。マニフェストのコミットピンはプレースホルダ） |
| 飛行機コックピットの計器プレート面の判読 | **未検証のまま**（パネル・ヨーク・スロットルは撮影済み。計器プレートは実装をコードで確認済みだが判読可能な実画面は未達） |
| Java版 Gradle ビルド | **未検証のまま**（本環境のネットワーク権限起因でデーモン通信が成立しない。手動パイプラインが代替として機能し、本回でも内容同一の再現を確認） |

## セッション19: 9車種目「路面電車」`ut:tram` の追加（2026-11-19）✅（Java＋共通データ。Bedrock/Horizon への反映は後続セッション）

- **定義の一致**: `common/vehicle-definitions.json` と Java `VehicleDefinition.builtins()` に同一パラメータで追加（鉄道、16.7 m/s、加速 1.0、制動 1.3、14.0×2.4×3.2 m、連結不可、先頭車、座席5）。JSON はパース再確認済み（9車種）。
- **ビルド**: `manual-build.sh` 成功。JAR **128,979 bytes・46クラス**、MD5 `5d7cfa99b181471ed11b494dbbf7460a`（3か所一致）。
- **専用サーバー回帰**: 起動・初期化OK・**定義9件**・`ut list`/`ut help` 応答・正常停止 rc=0 で合格。
- **ワールド内検証**（`screenshots/tram-*.png` 20枚、検証ドライバ `java/client-test/drive19.sh`、ログ `world-tram.log`）:
  - スポーン: 「Spawned ut:tram as data object … (no entity created)」（テストコース・環状線の2回）。
  - 外観: 側面（低床ボディ・緑帯・片側3か所の両開きドア・窓帯・シングルアームパンタグラフ・屋根上機器）、前面（大型フロントガラス・行先表示LED帯・スカート）を確認（tram-02-side / tram-03-front / tram-03b-front-close）。
  - 内装: スペクテーター車内カメラでベンチシート・握りポール・吊り革・天井照明・運転台仕切りを確認（tram-09-interior）。運転席視点は既存列車と同じ遮光ガラス越しの視界（tram-04-driver / tram-08b-state）。
  - G画面: 車種 ut:tram・速度・位置・進行方向・ドア/ライト状態・スロットルが表示され、ボタンでドア開・ライトONへ切替できた（tram-05-gscreen / tram-06-gscreen-doors-lights）。
  - ドア: 外観で3か所すべてのドアパネルが両側へスライドした開口を確認（tram-07-doors-open）。
  - ライト: 夜間に前面のヘッドライトグローと行先表示を確認（tram-10-lights-front）。
  - 走行: テストコースで約29 m（z 17.5 → 46.2）を手動走行し、`/ut stop` で 0.0 m/s の完全停止を確認（tram-08-driving、list 出力で追跡）。
  - **自動運転**: 環状線の線路上にスポーンし `/ut infra auto` で「Autopilot ON (Central Loop Line) … train 3 on this line」と登録。分離制御の適用（arc 50.0 での保持停止、Central への退避、遅延 +2〜+31 min の計測表示）を status と実画面（tram-11-autopilot: 環状線上で通勤列車と並ぶ路面電車）で確認。**路面電車は自動運転の対象にできる（列車として扱われる）**。検証後はOFF→削除し、自動運転は元の3本構成に復旧（後述の事象参照）。
- **事象と復旧**: 後片付けの自動運転トグル（最寄り車両が対象）の誤操作で、(1) 特急列車の自動運転をOFF化、(2) 再ON時に共有駅 Central の路線帰属が環状線側に判定され特急が環状線登録になる、(3) 環状線列車1本のOFF化、が起きた。(1)(2) は当該車両を削除し特急線中間（arc 約81）で再スポーン＋ON することで「Airport Express Line」として復旧（車両 UUID は c0dc89b4-63ee-4bc0-bb78-4ebe069f7ec6 に変更、車種・運行は同一）。(3) は真横での再ONで復旧。最終 status で環状線2本＋特急線1本の運行を確認し、ワールドは正常保存した。セッション中、環状線の遅延表示は最大 +771 min まで伸びた（3本競合＋Central の一時的占有が原因。終端駅到着でリセットされる設計）。
- **エンティティ監査 再実施23: 実コード一致 0 件**（パターン1の唯一の一致は Bedrock 禁止宣言コメントのみ。詳細は ENTITY-AUDIT.md 再実施23）。全23回すべて 0 件。
- **未実施（後続セッション）**: Bedrock/Horizon への路面電車反映、最終回帰、FINAL-REPORT-DRAFT の更新。Horizon のパリティテストは車種数8を固定 assert しているため、現状の共通 JSON（9車種）では cargo test の当該1件が失敗する見込み（本セッションでは cargo が VM に無く未実行。コード精査による指摘として記録）。

## セッション20（リニア新幹線の追加、2026-11-19 夕方）

- **定義の一致確認**: `common/vehicle-definitions.json`（python で再パースし車種順・値を確認）と `VehicleDefinition.builtins()` の `ut:maglev_shinkansen` が同一内容（rail / 130.0 / 加速 1.0 / 制動 1.4 / 28.0×2.9×3.7 / 連結不可 / 先頭車 / electric / 座席3）。共通 JSON は全10車種。
- **ビルド**: `java/manual-build.sh` 成功（javac エラーなし、46クラス）。JAR **131,088 bytes**、MD5 `e082d4c523bcb6a714009a1275811be5` が build/libs・server-test/mods・client-test/run/mods の3か所で一致。
- **専用サーバー回帰**（`java/server-test/run-server-test3.py`、ログ `server-test-run3.log`）: 合格。`[UT] ULTIMATE TRANSPORTATION initialized`、「Vehicle manager ready; **10 definitions loaded**」、`ut list` / `ut help` 応答、正常終了（rc=0）。
- **ワールド内検証**（`screenshots/maglev-*.png` 19枚、検証ドライバ `java/client-test/drive20.sh`、ログ `world-maglev.log`）:
  - スポーン: 「Spawned ut:maglev_shinkansen as data object … (no entity created)」（デッキ上と環状線上の2回）。
  - 外観: 側面（パールホワイト車体・藍帯＋マゼンタのアクセント・全長窓帯・車輪のない浮上スカートとガイドウェイ風ビーム・長いノーズ）、前面寄り（ノーズの流線型と帯の回り込み、運転台窓・行先表示）を確認（maglev-02-side / maglev-03-front34）。
  - 内装: スペクテーター車内カメラでクロスシート（青＋白ヘッドレスト）・荷棚・壁ライナー・天井照明帯を確認（maglev-04-interior / maglev-05-interior-rear）。運転席視点は既存列車と同じ遮光ガラス越しの視界（maglev-06-driver / maglev-06b-driver-day）。走行中の運転席視点では長いノーズ越しの前方視界を撮影（maglev-12-driving）。
  - G画面: 車種 ut:maglev_shinkansen・速度・位置・進行方向（yaw −90°）・ドア/ライト状態・スロットルが表示され、ボタンでドア開・ライトONへ切替できた（maglev-07-gscreen / maglev-08-gscreen-on）。
  - ドア: 外観で両開きドアの開口を確認（maglev-09-doors-open）。ライト: 夜間にノーズ先端と運転台脇のヘッドライトグローを確認（maglev-10-lights-night）。
  - 走行: 東向き直線を約4.2 km 手動走行。速度実測は 25 s 時点 25.5 m/s（抗力モデルの予測 24.7 m/s と近似）、その後 33.3 → 52.5 → **最高 62.6 m/s**（到達時点でも加速中）。本環境ではソフトウェア描画＋未生成チャンク生成で統合サーバーの tick が大幅低下しており、実時間ベースの加速・減速はモデル想定より緩やか（終端 130 m/s は抗力較正による設計値で、到達実測は本環境では未実施）。`/ut stop` でブレーキ保持が働き 62.6 → 54.2 → 33.1 → **0.0 m/s** の完全停止を list で追跡確認。
  - **自動運転**: 環状線の線路上にスポーンし `/ut infra auto` で「Autopilot ON (Central Loop Line) … train 3 on this line」と登録。arc 約50 → 105.7 まで実走行し、先行列車・閉塞による保持（信号赤現示）と遅延計測（+7 min 表示）を確認（maglev-13-autopilot、status 出力）。**リニアも自動運転の対象にできる（列車として扱われる）**。検証後は真横でOFF→削除し、最終 status で環状線2本＋特急線1本の元の運行復旧を確認、ワールドは正常保存（All dimensions are saved）。
- **エンティティ監査 再実施24: 実コード一致 0 件**（パターン1の唯一の一致は Bedrock 禁止宣言コメントのみ。詳細は ENTITY-AUDIT.md 再実施24）。全24回すべて 0 件。
- **未実施（後続セッション）**: Bedrock/Horizon への路面電車＋リニア反映（セッション22。Horizon のパリティテストは車種数8固定 assert のため10車種化の更新が必須で、本セッションでは指示どおり未変更）、品質改善（セッション21）、最終回帰と FINAL-REPORT-DRAFT の更新（セッション23）。リニアの終端速度 130 m/s の到達実測は本環境の tick 低下のため未実施（設計値としては抗力較正で保証）。

## セッション22-Bedrock（2026-11-19）検証結果
- `node --check bedrock/behavior_packs/ut_bp/scripts/main.js`: 構文 OK（main.js 77,388 bytes）。
- ロジック実行ハーネス `bedrock/tests/logic-test.mjs`: **全201チェック合格**（従来138から +63）。内訳: 共通定義パリティ（10車種。バス/トラックの battery 化を含む）、時刻表・路線幾何・信号、模擬運行、フリート競合（t=550 の対向競合は退避に変わり、列車2が Central へ退避・遅延 ≈110s・退避後の間隔 ≥45m を確認。Harbor ボード t=560 の遅延表示は +1 min → +2 min に変化）、間隔不変条件の 2040 秒スイープ、路面電車/リニア定義と追加シャトル（t=160 路面電車 arc ≈219.24m、t=100 リニア arc ≈30.40m）、駅構造プラン（120セル・一意性・安全線/屋根）とホームドアセル（20セル）、地形サンプリング（平地/1段登坂/壁/水面/下坂）、充電判定、鍵所持判定、A*＋左側通行オフセット＋道路/駐車スキャン、保存/復元往復。
- `.mcaddon` 再生成: 26,118 bytes・12エントリ。展開して behavior_packs / resource_packs がソースと完全一致することを確認。パックバージョンは BP/RP とも 0.4.0（UUID 不変）。
- エンティティ監査（Bedrock 分）: `spawnEntity` 等のパターンは禁止宣言コメント（main.js ヘッダー）のみで実コード一致 0 件。
- **実機（PC/モバイル/コンソール）および Realms での動作は未検証**（フォーム表示・ブロック再配置・駅建築・ドア開閉の実挙動は実機未確認）。
## セッション22-Rust 追記（2026-11-19）: Horizon/Rust の全89テスト

- `cargo build --workspace`: 成功、警告ゼロ。
- `cargo test --workspace`: **全89件合格**（ut-core 74件＋ut-horizon-adapter 10件＋ut-render 5件）。セッション開始時点は65件合格＋パリティテスト1件失敗（車種数8固定 assert）だった。
- セッション22での追加・変更テスト:
  - パリティ（ut-core lib）: 10車種化。路面電車（16.7 m/s・14.0 m・非連結・先頭車・座席5・車輪/パンタグラフ有）とリニア（**138.9 m/s = 500 km/h**・28.0 m・浮上スカート/ノーズ有・車輪/パンタグラフ無）を assert。
  - ut-render: リニアのレンダリングにスカートが出て車輪・パンタグラフが出ないこと、路面電車に車輪・パンタグラフが出ること。
  - traffic/autopilot: ブロッカー特定、発車ブロッカーの対象列車、譲り判定の各ケース（再開/退避継続/UUID 先行）、停車保持→退避→譲り→再開の全遷移、途中駅競合での退避、同方向キューでは退避しないこと。
  - アダプタ: **終点デッドロック解消テスト**（Harbor 停車列車と空港終点列車の保持し合いが退避・譲りで解け、最小間隔 ≥2.9 m を維持、譲った列車が再開する）。道路系4件（1段登坂＋pitch 追従、壁での停止（速度 0）、駐車＋充電器でのみ充電（5 秒で 0.5→0.7、対照車両は不変）、道路グリッド経由の自動運転で目標へ到着）。
  - vehicle: 道路EVのバッテリー消費（全開100秒で約半減）と空バッテリーでの駆動停止、非道路車両はゲートされないこと、鍵なしでは施錠/解錠/運転ができないこと。
  - roadnav: A* の最短路・障害物迂回・到達不能、64 m ルールの最近セル、左側通行ウェイポイント（直線とコーナー）、追従の直進到着・行き詰まり 4 秒検出・反転時の制動、充電の両条件と 25 秒満充電。
  - station: Harbor プランの全パーツ（警戒帯/主面/スカート/屋根/柱/ベンチ4/看板1）、決定的（同一入力→同一プラン）、surface のみ上書き可・他は air-only、看板テキスト ["Harbor", "Station"]、ホームドア開閉規則の境界（±3.5 m・0.05 m/s・ドア開）。
- **Horizon 実機（MOD ロード・描画・実ブロック読み取り・駅プランの実配置）は未検証**。検証はモックホスト＋純ロジックの単体テストまで。

## 割り込みセッション（車の自動運転・EV・充電・鍵）検証記録（2026-11-19）

実施環境: Java版クライアント（Xvfb＋ソフトウェア描画）＋統合サーバー、ワールド「New World」、ドライバ `java/client-test/drive21.sh`、ログ `java/client-test/world-autopilot.log`。テストコース: (585〜660, 580〜648) の石プラットフォーム（上面 y=100）に道路ブロック帯（z=600〜602、x=585〜645）、駐車ブロック (645,100,601)、充電器 (645,100,599) を配置。

- [x] 道路/駐車/充電器ブロックの配置と見た目（破線センターライン、Pマーク、稲妻）— autopilot-01-course.png / autopilot-04-blocks-car.png
- [x] スポーン時の施錠＋鍵付与（チャット通知、鍵アイテムの CUSTOM_DATA に車両UUID/車種、表示名）— /data でインベントリNBTを確認
- [x] 自動運転（座標指定、道路＋オフロード混成）: 発進メッセージ（道路ブロック経由）→ 走行（途中 5.4 m/s で記録）→ 到着。消費 30%→28%
- [x] 自動運転（一覧選択 list→go 1）: 駐車ブロックへ最終減速つきで到着（645.6, 101.0, 602.0）
- [x] 自動運転（マップ画面 menu）: 画面表示（駅=黄・駐車=水色・自車中心、ホバーで名称表示）→ 駐車ドットをクリック → 発進→即到着 — autopilot-05-map-menu.png / autopilot-05c-state.png
- [x] 充電: 駐車＋充電器隣接で 28%→68%→（15秒後）100% を実測
- [x] バッテリー切れ: スポット外で 0% にし W 3秒 → 位置 (622.0, 64.0, 513.2)・速度 0.0 のまま不変
- [x] 鍵なし運転不可: /clear で鍵2個を除去 → W 3秒 → 不変＋アクションバー警告「この車両は施錠されています。対応する車両キーが必要です。」— ev-03-locked.png
- [x] 鍵なし解錠の拒否: 「解錠には対応する車両キーが必要です。」
- [x] 鍵の再発行と解錠後の走行: /ut key → /ut unlock → 旋回＋W で斜面を登り (623.0, 70.8, 510.8) へ移動
- [x] G画面: 「バッテリー: 100%」「施錠: あり（鍵が必要）」を表示 — ev-01-gscreen.png（修正前は施錠行がボタンに重なっていたため表示開始位置を上方へ移動して修正）
- [x] 鍵アイコンの描画: items/*.json 追加後に金色キーとして表示 — ev-04-key-inventory.png（追加前は欠落テクスチャ表示だった）
- [x] 旧セーブ移行: 復元された既存車両が battery/unlocked 表示で正常動作、鉄道自動運転も継続
- [x] 専用サーバー回帰（最終JAR）: ブロック/アイテム登録ログ、定義10件ロード、ut list/help 応答（drive/lock/key/battery のヘルプ含む）、クリーン停止 rc=0
- [x] リニア500 km/h化: 共通JSON＋Java定義の maxSpeed=138.9 を確認（回帰の定義ロードに含む）。実走行での 138.9 m/s 到達は tick 低下環境のため未測定（セッション20の実測 62.6 m/s と同じ事情）
- [ ] city_bus / freight_truck での自動運転・充電・鍵の実走行（city_car と同一コードパスのため未実施）
- [ ] 2人目プレイヤーでの鍵検証（本環境のネットワーク制限により未実施）
- [ ] 広幅道路での左側通行の目視分離確認

## セッション23（最終完全チェック）検証記録（2026-11-19）

最終報告（20:30 配信）前の最終回帰。セッション21（品質改善）がクライアント使用中のため、クライアントを使わない項目を先行実施し、ワールド内スモークはセッション21完了後に実施する。

- [x] Java 再ビルド（`java/manual-build.sh`）: javac 成功、**55クラス、JAR 169,708 bytes**。新ビルドの MD5 は配備済みコピーと異なるが、展開後の全ファイルがバイト単位で同一であることを確認（差は zip タイムスタンプのみ。最終回帰2と同じ性質）。
- [x] Java 専用サーバー回帰（`run-server-test3.py`、ログ `server-test-run3.log`）: 起動76秒、`[UT] ULTIMATE TRANSPORTATION initialized (entity-free transport)`、「Vehicle manager ready; **10 definitions loaded**」、`ut list` / `ut help` 応答、正常停止 rc=0 で合格。
- [x] Bedrock: `node --check` OK、ロジック実行ハーネス **全201チェック合格**（失敗0）。`.mcaddon`（26,119 bytes、パック 0.4.0）を展開し、収録5ファイルすべてが現行ソースとバイト一致することを確認（再生成不要）。
- [x] Rust: `cargo build --workspace` 成功（警告0）、`cargo test --workspace` **全89件合格**（ut-core 74＋アダプタ 10＋ut-render 5、失敗0）。
- [x] エンティティ監査 最終実施（再実施26）: 全ソース＋検証ドライバ対象で**実コード一致 0 件**。初回から最終回まで**全26回すべて 0 件**で終了（記録は `reports/ENTITY-AUDIT.md`、生ログ `reports/ENTITY-AUDIT-raw.txt`）。
- [x] ワールド内スモーク（セッション23、セッション21完了後に実施。ログ `java/client-test/world-final3.log`、スクリーンショット `final3-*.png`）: 既存ワールド「New World」に再参加し、**全14車両の復元**、**両路線の自動運転の継続運行**（status 2回比較で環状線 1dd68f02 が arc 0.1→126.5、e3d60ff9 が 126.5→191.6、特急 a925493f が 93.5→231.5 と実際に移動し、駅停車・発車が続いていることを確認）、両路線の信号3現示、ボードの `(live)` 行・「遅延 +3 min」・「まもなく到着します」、**建築済み駅全5面の復元**、道路車両のバッテリー/施錠状態の復元を確認。city_car の spawn（no entity created）→ 解錠 → board → 約75 m 走行（バッテリー 100%→96%）→ `/ut stop` で 0.0 m/s → leave → remove まで確認し、テスト車両は除去済み。ワールドは正常保存（"All dimensions are saved"）で終了。なおセッション21も同等のスモークを実施済み（TESTS.md セッション21節）。

## セッション21（品質改善）テスト結果（2026-11-19 夜）

最終ビルド（JAR 169,708 bytes / 55クラス）＋実クライアントで実施。

- [x] **Bedrock リニア速度修正**: main.js の maglev maxSpeed 130.0 → 138.9、`node --check` OK、ロジックテスト **全201チェック合格**、`.mcaddon` 再生成（26,119 bytes、展開内容とソースのバイト一致を確認）。
- [x] **Central 駅ホームドアの開扉近接撮影**: 特急フェイスで開扉の瞬間を取得（`screenshots/quality-campx-46.png`、対照: campx-38 / campx-42）。セッション14の残項目を解消。
- [x] **黄色信号 6 m/s キャップの実測**: 統制サンプル（arc 174.9、速度 6.0、次閉塞 YELLOW、他制約は非拘束）＋過去ログ2件＋コード（YELLOW_CAP_MPS=6.0）で確認。退避走行は別プロファイル（RED でも 9.3 m/s を観測）であることも記録。
- [x] **同一線区3本の自動運転**: 路面電車を3本目として投入し、2回のポーリングで arc 非重複・運行継続を確認。遅延増大（+171 min）とスループット低下も記録。長期安定性は未検証のまま。
- [x] **リニア 138.9 m/s 再挑戦**: プローブ方式はレジストリ同期必須のため不成立（理由を記録）。実クライアント2ランで最高 95.3 m/s / 103.7 m/s（無人継続で 109.3 m/s）。**終端速度 138.9 は未到達（設計値）**。
- [x] **新機能の保存・再読み込み**: 5フェイス復元・自動運転の自動再開・バッテリー/施錠状態の復元・永続化された鍵での施錠車両の運転（100%→98%）を確認。鍵なし側の単独分離は未実施（鍵の自動再拾得のため。保存前は割り込みセッションで検証済み）。
- [x] **バス/トラックの車種別実走行**: city_bus・freight_truck とも目的地走行→駐車ブロック中心整列→隣接充電器での充電（30%設定→100%）を実証。バス初回試行は湖畔の段差で壁停止（設計どおり）し、平地で再実施し完走。
- [x] **広幅道路（5 m）の左側通行分離**: 東行き z≈329.7 / 西行き z≈331.4（中心 330.5、設計オフセット ±1.05 m）で対向分離を確認。
- [ ] **飛行機の計器プレート判読**: 操縦席から再撮影したが判読できず（`screenshots/quality-plane-panel.png`）。未検証のまま。
- [x] **ワールド内スモーク（セッション23の保留項目への回答）**: 再参加時に全14車両が復元され、環状線・特急線の自動運転が稼働、5フェイスの駅構造物と発車ボードが復旧していることを確認。セッション21の全テスト終了後も自動運転は継続稼働し、正常保存（"All dimensions are saved"）で終了した。
- 品質上の発見（不具合として記録、未修正）: (1) Central 共用駅での路線間グリッドロック（存在ベース障害判定の相互保持。車両削除で復旧。多路線の長期安定性は未検証）。(2) 降車後も車両が最後のスロットルを保持し無人で加速を続ける（リニアで 103.7 → 109.3 m/s を観測。`/ut stop` 後の降車で回避可能）。

## 不具合修正セッション（最終報告後フォローアップ）テスト結果（2026-11-19 夜）

セッション21で記録した既知の不具合2件の修正と検証。対象ビルド: Java JAR **170,172 bytes / 55クラス**（MD5 `d94de4e07586d8b693d84df2c77d4a4a`、セッション23の 169,708 bytes から更新）。

- [x] **Java 再ビルド＋専用サーバー回帰**: `java/manual-build.sh` 成功。`run-server-test3.py` 合格（起動32秒、初期化ログ、定義10件ロード、`ut list` / `ut help` 応答、正常停止 rc=0。Yggdrasil の SSL エラーは既知の環境事象で無関係）。
- [x] **不具合1（Central 共用駅での路線間グリッドロック）修正**: `InfraManager` の障害スパンに「他路線（foreign）」属性を導入。共用駅ゾーンに立つ他路線列車は、自列車の行き先駅に停車中の場合のみ発車ブロッカーになり、「区間内の対向列車」としては扱わないよう変更。発車保持側も、他路線ブロッカーに対しては退避を開始せず保持のみとした（退避しても解消しないため）。同一路線内の分離制御・退避・譲り（セッション16）には手を入れていない。
- [x] **不具合1 ワールド内検証**（ログ `java/client-test/world-fix.log`、スクリーンショット `fix-*.png`）: 環状線2本＋特急1本の自動運転を `/ut infra status` で15回・約6.5分間ポーリングし、凍結が再発しないことを確認。修正前に arc 23.0 で15分以上凍結した環状線 `1dd68f02` は Central への退避を完了して arc 0.0 で「yielding at Central」に入り、その後 Central を発車して通常運行に復帰した。特急 `a925493f` も Central 停車→発車を複数回完了。遅延は終点到着でリセットされ、恒久的な保持は発生しなかった。
- [x] **不具合2（降車後も車両がスロットルを保持）修正**: `VehicleManager.disembark()` で、降車したのが運転席（seat 0）の場合に編成先頭車両の `throttle = 0` / `brake = 1.0` を設定するよう変更（道路運転のドライバー離脱時の既存処理と同じ方針。stopHold は使わないため、新しいドライバーの入力パケットで即座に上書きされる）。あわせて、切断時にも同じラッチとライダーエントリの残留が起きていたため、`ServerPlayConnectionEvents.DISCONNECT` から `disembark` を呼ぶクリーンアップを追加。
- [x] **不具合2 ワールド内検証**（セッション21のリニア再現手順）: リニアに乗車し W 長押しで **21.3 m/s** まで加速 → **W を押したまま**チャットを開いて `/ut leave` で降車 → 約11秒後に **7.8 m/s**、約26秒後に **0.0 m/s** まで減速し、以後3回のサンプリングでも位置不変・速度 0.0 のまま停止継続（無人加速なし）。同じ車両に再乗車して通常走行（6.0 m/s）できることも確認し、強制ブレーキが新しいドライバーの入力で上書きされることを実証。検証用リニアと足場ブロックは除去済み、ワールドは正常保存（"All dimensions are saved"）で終了。
- [x] **Bedrock 反映**: 不具合2と同種の保持（フォームで設定したスロットルが降車後も残る）が存在したため修正。駆動ユニット（編成時は先頭）を停止させる `stopDriveUnit` を追加し、降車ハンドラ（運転席の場合）と新規 `playerLeave` 購読で呼ぶようにした。ロジックテストに2チェック追加し **全203チェック合格**（従来201）。`.mcaddon` 再生成 **26,706 bytes**（12エントリ、収録5ファイルすべてが現行ソースとバイト一致）。不具合1については、フリートシミュレーション `simulatedFleet` が路線ごとの決定的計算で路線間の障害という概念自体が無いため**該当なし**。
- [x] **Rust 反映**: 両件とも**該当なし**（コード無変更）。不具合1: アダプタの障害スナップショットは自路線の自動運転列車のみで構成され、駅ゾーンを理由に他路線列車を取り込む仕組みが無い。不具合2: ドライバー入力の受信・保持経路自体が存在せず（`riders` はデータのみ）、唯一のドライバー不在経路である道路運転は既にスロットルをゼロにしている。無変更のまま `cargo build --workspace` 成功・**全89テスト合格**を再確認。
- [x] **エンティティ監査 再実施27**: 全ソース＋検証ドライバ対象で**実コード一致 0 件**（全27回すべて 0 件。記録は `reports/ENTITY-AUDIT.md` / `ENTITY-AUDIT-raw.txt`）。
- 未検証のまま残るもの: 複数路線・複数列車の数時間単位の長期安定性（本検証は約6.5分間のポーリング）、Bedrock 実機/Realms、Horizon 実機、マルチプレイ目視確認、リニア終端速度、計器プレート判読、Gradle ビルド（いずれも従来どおり）。

## 改善セッション（サウンド担当）: 車両サウンドの実装と検証（2026-11-19）

- [x] **実装**: サウンドイベント9件を新規登録（`dev.ut.sound.UtSounds`、初期化クラスへの登録呼び出し1行）。音源はプログラム生成したオリジナル .ogg 9点（鉄道/道路/航空/水上の走行ループ4種、ドア開閉2種、発車/到着チャイム2種、通知音1種）を `assets/ultimate_transportation/sounds/` に同梱し、`sounds.json` でイベントに紐付け。バニラ音源の流用なし。字幕キー（en_us / ja_jp）も追加。
- [x] **再生方式**: クライアント側のみ（`dev.ut.client.sound.VehicleSoundManager` / `VehicleEngineSound`）。同期済みの車両データ（速度・ドア状態・位置）だけを読み、エンティティには一切関与しない。走行ループはカテゴリ別の音色で、音量・ピッチが速度に連動し、距離減衰は手動計算（約56 mで無音）。ドア音は約40 m以内、鉄道チャイムはドア開閉と停車・発車のパターン検出（自動運転・手動共通）、道路の自動運転通知音は「運転キーを押していないのに発進/停止した」ことによる推定方式（クライアントに自動運転フラグが同期されないための設計判断。MANUAL.md に明記）。
- [x] **ビルド**: `java/manual-build.sh` で再ビルド成功（javac OK、当時のツリーで60クラス、JAR 233,963 bytes、MD5 `2feada60f13a7a64094eec4aaf46cb69`。9つの .ogg と sounds.json の同梱を確認）。並行セッションが同じツリーを編集中のため、最終成果物 JAR は統合時に再ビルドされる前提で、本節の数値はサウンド担当のビルド時点のもの。
- [x] **専用サーバー回帰**: 初期化（`[UT] Sound events registered` を含む）・定義10件ロード・正常停止（rc=0）を確認。
- [x] **ワールド内検証（隔離環境で実施）**: 並行セッションとクライアント/ワールドが競合したため、検証は専用ディスプレイ（:100）とコピーワールド（run-sound、検証後に削除）で隔離して実施。VM に音声デバイスが無く既定では SoundSystem が起動しないため、検証時のみ OpenAL の null ドライバ（`ALSOFT_DRIVERS=null`、起動方法の調整でありコード変更ではない）を使い、`OpenAL initialized on device No Output` / `Sound engine started` を確認。再生発火の証拠としてクライアントログ（`java/client-test/world-sound2.log`）に次を確認: `door_open` / `door_close`（通勤列車、G画面のドア開閉）、`engine loop start/stop`（鉄道・道路の両カテゴリ）、`chime_depart`（ドア閉→発車）、`chime_arrive`（停車→ドア開、約86 m走行後）、`notify (autopilot start inferred)`（車の自動運転 `/ut drive point` 発進時）。sounds.json の読み込みエラーや自前イベントの再生失敗警告は無し（無関係なバニラの salmon 環境音の警告のみ）。
- [ ] **到着通知音（道路の自動運転）**: 発進側は確認済み。到着側は、検証用コピーワールドの地形（湖畔のテストコース脇）で自動運転が2回とも発進直後に障害物停止となり到着まで走行できなかったため未確認。再生経路・条件判定は発進通知と同一コード（ピッチ違い）であり、コード上は実装済み。
- [ ] **聞き取り自体の確認**: ヘッドレス環境のため不可。上記のとおり「サウンドエンジンの起動＋再生イベントの発火＋リソース読み込み」を証拠とし、実際の聞こえ方は実機（音声デバイスのある環境）で未検証。
- [x] **エンティティ監査 再実施28**: 全ソース＋検証ドライバ対象で**実コード一致 0 件**（全28回すべて 0 件。記録は `reports/ENTITY-AUDIT.md` / `ENTITY-AUDIT-raw.txt`）。
- 共有ファイルへの編集（最小限）: `UltimateTransportation.java`（import＋`UtSounds.register();` 1行）、`UltimateTransportationClient.java`（import＋`VehicleSoundManager.register();` 1行）、`lang/en_us.json`・`lang/ja_jp.json`（字幕キー4件ずつ追加）。他担当の領域（RoadDriveManager、DestinationMapScreen、InfraManager、画面UI、ポーズ/乗車）には手を入れていない。
- 検証中に遭遇した事象: 並行セッション作業中の mixin（着座ポーズ用 `PlayerEntityRendererMixin`）の注入記述子が当時のツリーでは不正で、その時点の統合 JAR ではクライアントが起動時にクラッシュした（サウンド側の問題ではない。他セッションの担当領域であり、サウンド検証は mixin 構成を除いた隔離コピーで実施した）。

## 改善セッション（本隊: 項目1〜7・13・14・16・18）の検証記録（2026-11-19）

検証環境: 隔離 gameDir `java/client-test/run-improve/`（並行セッションと X ディスプレイ/ポインタを共有するため、検証ワールドはコピーを使用。原本は `java/client-test/run/saves/New World`）。時刻はクライアントログ（UTC）表記。スクリーンショットは `screenshots/improve-*`。

- [x] **項目1 ワールド生成時の Mod ブロック散在の修正**: 原因はワールド生成でも自動配置でもなく、シングルトン（`VehicleManager.INSTANCE` / `InfraManager.INSTANCE`）の静的状態がサーバー停止/ワールド切替で消去されず、同一 JVM セッション内の別ワールドへ車両・アンカー・建築済み駅登録・自動運転が漏洩すること（コード上で特定）。修正前を完全に再現した jar（リセット登録を全て外したもの）で再現: New World の車両14両が新規ワールド FreshTest2 に同一 UUID で出現し（13:38:49 の `/ut list`）、漏洩したバスの Y 座標が FreshTest2 の地形に適応して変化＝漏洩状態が実際に tick していた。FreshTest2 のセーブには他ワールドの車両データが永続化されてしまった（汚染の証拠）。修正（`bindPersistence` 先頭での `resetState()` 呼び出し＋ SERVER_STOPPED での両マネージャ初期化、クライアント側ストアも切断時にクリア）後の新規ワールド FreshTest3 では `/ut list` 空（13:50:19）、`/ut infra status` はアンカー未設定・建築済み駅なし、道路/駐車/充電器ブロックの fill 走査で複数回の「No blocks were filled」を確認。プレイヤーの明示操作なしに Mod ブロック・車両が存在しないことを確認した。
- [x] **項目2 操作の強化**: 右クリック乗車（同期データの車両ボックスへのレイキャスト判定、ブロックのヒットが近ければそちらを優先）を実装し、バスへ鍵を持った右クリックで乗車成功（14:11:32「乗車しました（座席 0）」）。素手での右クリックは1回試行で乗車しなかった（クリック喪失かは切り分け未了、記録として残す）。キーバインド追加: O=ドア開閉、K=ライト、R=立つ/座る、X=自動運転停止（長押し、項目4）。K は車でライト OFF→ON を操作画面表示で確認。操作画面はドア/ライトボタンに現在状態を表示するよう改善。
- [x] **項目3 自動運転中の手動ボタン無効化**: 同期エントリに自動運転フラグ（鉄道 `InfraManager.isAutopilot` / 車 `RoadDriveManager.isDriving`）を追加し、操作画面の加速/減速/停止ボタンを無効化＋注記文を表示。鉄道（ループ線自動運転中、走行 2.3 m/s）と車（自動運転中 6.5 m/s）の両方で、ボタンが暗転しドア/ライト/閉じるは有効なままであることを撮影確認。
- [x] **項目4 長押し停止キー（X、0.5秒）**: 鉄道: 短押し（約0.15秒）では自動運転継続、長押し（約0.9秒）でアクションバー「自動運転を停止しました」表示＋速度 0.0 m/s＋ボタン再有効化を確認。車: 自動運転の開始・走行・到着と項目3の無効化は確認したが、走行中の X 操作は検証ワールドの地形では到達可能な自動運転が短距離（数秒）か到達不能のどちらかで、走行中に間に合わず未撮影。停止処理は鉄道と同一のキー処理・同一のアクション経路（サーバー側で `RoadDriveManager.cancel` に分岐）であり、コード上は確認済み。
- [x] **項目5 座りポーズ**: バニラのトロッコ乗車時と同じ描画経路（`BipedEntityRenderState.hasVehicle` を描画状態に立てるクライアント mixin）で実装。エンティティは使わない。クライアントは mixin 有効のまま正常起動し（required=true のため注入失敗なら起動しない）、着座中の三人称表示でプレイヤーモデルが描画されることを確認。ただし全身（脚の座りポーズ）が写るクリーンなスクリーンショットは取得できなかった: 全車種の座席が囲われた室内か狭いベンチ列にあり、三人称カメラが車両形状にめり込むため（フェリー客室で複数回試行）。到達範囲は「バニラ同一のポーズ経路を有効化し、モデル描画までは確認。脚部の目視確認は未了」。
- [x] **項目6 車内歩行**: R キー（または `/ut stand`）で立つ/座るを切替。立つと座席拘束が外れ、車両の移動・回転に運ばれながら車内を歩ける（車両枠内へクランプ）。バス: 立ち上がり→後方へ約5 m 移動→最寄り座席に着座を確認。電車: 自動運転で走行中に立ったまま位置が運ばれること（12秒で約2.3 m 移動）を確認。2両編成: 停車中の通勤列車先頭車で立ち、約18.1 m（約3.0 m/s）を歩いて連結部を越え2両目に到達、2両目で着座、立ったまま `/ut leave` で降車まで確認。検証中に「静止時のクランプ再テレポートが歩行を阻害する」不具合（回転した車両では浮動小数点誤差で等値判定が常時不成立）を発見し、微小誤差ガード（1e-6）を入れて修正・再確認した。制約: バスは立ったときの視点が屋根にめり込み白飛びする（移動・着座等の機構は動作。電車・フェリーの室内は問題なし）。
- [x] **項目7 ドアアニメーション（全車種）**: 全車種共通のクライアント側アニメーション（同期済み doorsOpen から約0.5秒のスライド、フレーム時間ベース）に統一。従来ドア自体が無かった飛行機（左壁に出入口＋スライドパネル新設）と、静止パネルだったフェリー（船室後壁のスライドドア化）にも実装。ワールド内確認: バスは連写でスライド途中のフレームを撮影。電車は走行中の連写（項目18の撮影時）に開閉途中のドアパネルを撮影。車・飛行機・フェリーは運転席（座席0）からの O キーで開状態への切替を操作画面表示で確認（ドア/ライト切替は既存設計どおり運転手のみ。乗客・立席では効かない）。飛行機/フェリーの開閉途中フレームの連写は、囲われた室内と共有ポインタ環境のため取得できなかった（機構は全車種同一コード）。
- [x] **項目13 乗車中の自由視点**: 座席追従が yaw/pitch を上書きしないよう変更（鉄道自動運転側の再着座も同様）。バス乗車中にマウスで視点を回し、車両前方から外れた視界が tick をまたいで維持されることを撮影確認。なおサーバー側の `/data get entity ... Rotation` は従来どおり [0.0f, 5.0f] を返し続けたが、これはサーバーが保持する回転値の表示であり、クライアントのカメラ自体は自由に動くことを目視で確認した。
- [x] **項目14 クリエイティブタブ**: Mod 専用タブ `ultimate_transportation:main`（アイコン=道路ブロック）を新設し、道路/駐車/充電器ブロックと車両キーを登録。クリエイティブモードの検索で4アイテムすべてが表示されることを撮影確認（検索に出るのはグループ所属アイテムのみ）。ただしタブ自体のスクリーンショットと、クリックでの取り出しは共有ポインタ環境で成功しなかった（バニラのオーク原木でも同じ操作が失敗する対照実験済み＝Mod 側の問題ではない）。
- [x] **項目16 A/D 反転バグ修正**: 根本原因はクライアント入力送信側の符号（左キーで steer=+2.0 を送り、サーバー側 `yaw += steer` と前方向定義（yaw 増加=右旋回）の組で A が右旋回になっていた）。送信側を左=-2.0/右=+2.0 に修正（操作画面経由は steer 0、道路自動運転は絶対ヨー計算のため無関係＝反転は入力ペイロード経路のみとコード確認）。ワールド内実走: 車で W+A 保持でヨー 0°→-60°（左旋回、位置も左へ湾曲）、W+D 保持で -60°→0°（右旋回）を確認。
- [x] **項目18 滑らかさ**: クライアント描画に同期間補間を導入（直近2スナップショット間を壁時計で線形補間、1区間遅れ、ヨーは最短弧）。座席追従も補間済みエントリから計算し `resetPosition()` でプレイヤー自身の補間ジャンプを抑止。ドアアニメーションは既存のフレーム時間ベースを維持。線路脇連写で、12.0 m/s の列車が画面を横切る全フレームで位置が進み続けること（凍結フレームなし）、3.5 m/s の列車の接近シーケンスが連続していることを確認。ただし本環境の画面取得は約1.3秒/フレーム（llvmpipe）が限界で、100 ms 単位のカクつきの有無を撮影だけで厳密に切り分けることはできない。補間そのものは実装による保証＋連続フレームの目視確認までを到達範囲とする。
- [x] **最終ビルドと回帰**: 並行セッション（サウンド/ルート）の変更を含む最終ツリーで `java/manual-build.sh` 再ビルド成功（**71クラス**）。JAR は **268,383 bytes**（MD5 `9ecab7cef059f71a2fb7008392087ac2`、2026-11-19 15:07 UTC ビルド）。専用サーバー回帰合格（初期化、定義10件ロード「[UT] Vehicle manager ready; 10 definitions loaded」、コマンド実行、正常停止 rc=0）。
- [x] **エンティティ監査 再実施30**: 実コード一致 0 件（全30回すべて 0 件。記録は `reports/ENTITY-AUDIT.md` / `ENTITY-AUDIT-raw.txt`）。
- 共有ファイルへの配慮: 並行セッション担当ファイル（RoadDriveManager、DestinationMapScreen、drive 系ペイロード、サウンド関連）には手を入れていない（公開 API の呼び出しのみ）。記録ファイルはすべて末尾追記のみ。

### 最終値の訂正（本隊セッション終了時点）

上記の「最終ビルドと回帰」で記録した JAR 268,383 bytes / 71クラス（MD5 `9ecab7ce…`）は本隊の初回最終ビルド時点の値。その後、並行セッション（ルート計算担当）の最終編集（`RoadDriveManager.java`、`DestinationMapScreen.java`）がツリーに入り再ビルドされたため、本セッション終了時点の確定値は次のとおり: **JAR 266,904 bytes、jar 内 .class 72件（javac 表示 70 classes）、MD5 `b9b848fa8d4b3b3d31f25229605557e2`**（2026-11-19 15:14 UTC ビルド）。この最終 JAR でも専用サーバー回帰を再実施し合格した（15:16:37 初期化、15:17:09 定義10件ロード、15:17:25 全チャンク保存＝正常停止）。

## 改善セッション・ルート計算担当（項目9〜12・15・17・18ステアリング、2026-11-19）

対象: Java版のみ。担当ファイル: road/RoadDriveManager（全面改訂）、network/DestinationListPayload（ルートポリライン追加）、client/screen/DestinationMapScreen（ルート線表示）、command/UtCommands（driveMenu のみ最小変更＝プレビューと現在ルートの受け渡し）。検証用に専用コース（石プラットフォーム上の道路2車線＋接続路＋駐車ブロック2箇所）をコピーワールド RouteTest に設営し、Xvfb :101 の専用クライアントで実施。

### 項目9: ルート計算の高速化
- ボトルネック特定: (1) 道路走査がカラムごとに world.getChunk を呼び、y方向に最大17段の getBlockState を全窓で実行。(2) A* がボクシングマップ＋経路再構築で先頭挿入 O(n²)。(3) プラン毎に対象エリアを再走査。
- 対策: チャンクキャッシュ付き WorldView（チャンク取得はチャンク毎に1回）、MOTION_BLOCKING ハイトマップで走査開始高さを制限（結果は同一）、A* を配列インデックス化（g/来歴を配列、再構築は逆走＋反転）、道路セルの障害物フィルタは Planner 内で1回だけ計算し複数目的地のプレビューで共有、A* の辺コストに非道路隣接ペナルティ（道路中央寄り＝左側通行オフセットが路上に残る）。
- 実測（同一ワールド・同一区間。旧JAR実物は並行セッションのJAR上書き競合で失われたため、旧方式は hot path のみ忠実に再現した計測用スイッチ -Dut.legacyPlan=true で測定。スイッチは納品前に除去済み。3セッション並行のCPU競合下のため絶対値にはばらつきあり）:
  - 区間A（専用コース66m、道路セル約630）: 旧 total 中央値 約74ms（実測 7〜192ms、scan 5〜165ms、astar 最大173ms）→ 新 total 中央値 約17ms（実測 2〜69ms、astar 0〜6ms）。
  - 区間B（141m、道路セル786）: 旧 67/9ms → 新 7/66ms。
  - 大ボックス（未読み込みチャンクを含む300m超スパン）: 旧 802/370ms（scan が支配的）→ 新 83/169ms（到達不能判定込み）。
  - 障害物込みの計画（項目9と15の両立）: 壁迂回 total 6ms、トラック回避 total 8ms、完全包囲の拒否判定 total 16ms。いずれも実用範囲。
  - 例外的な最悪値: 未生成エリアへの長距離プラン初回は scan 805ms（384幅クランプボックスのチャンク探査が支配的）。読み込み済みエリアでは発生しない。

### 項目10: 運転前に全経路を計算
- startDrive は planRoute で経路全体（道路A*→ウェイポイント列、直行、迂回候補）を計算・検証し終えてから Drive を登録する方式に変更。走行中の逐次再計算は無く、tick は計画済みウェイポイントの追従のみ。

### 項目11: 到達不能の明示
- 候補ルートを物理の地形ルール（水NG・段差1.15m超NG・地面のない区間NG・他車両キープアウト・目的地の水没/標高差）で0.75m刻みに全ステップ検証し、通れる候補が無い場合は「自動運転を開始できません: <目的地> — 到達不能です（理由）」を表示して発車しない。
- 検証（いずれも表示＋無発車を確認）: 5×5リングで完全包囲した目的地（理由: 登れない段差・壁、screenshots/route-27-ring-refusal.png）／プラットフォーム外の座標 (860,700)（理由: 地面のない区間）／同一地点に重複スポーンした車両が進路を塞ぐケース（理由: 他の車両）／水没スポーン地点からの発車（理由: 出発地点が水に浸かっています）。
- 既知のモデル限界: 到達可否判定は物理（VehicleManager.pathBlocked）と同じ中心線サンプリングのため、1セル対角コーナーの隙間は物理同様に通過可能と判定される（壁リングの角をすり抜けるケースで確認。物理側の仕様と一致しており不整合ではない）。

### 項目12: マップでのルート表示
- DestinationListPayload に各目的地の計算済みルート（ポリライン）・到達可否と、走行中ルート（activeRoute）を追加。マップ画面でホバー中の目的地ルートを緑（到達可能）/赤（到達不可＋×印）で描画し、走行中は現在ルートを水色で表示。ホバー時はラベル＋「クリックで自動運転開始／到達できません」を表示し、クリックでそのまま発車できる。
- 検証中に判明した表示上の問題を修正: 遠方構造物（最大約2,400m）に合わせて範囲を取ると近距離ルートが数ピクセルに潰れるため、表示範囲に上限（約320m）を設け、範囲外の目的地は画面端に張り付けて表示するよう変更（MANUAL.md に明記）。
- スクリーンショット: screenshots/route-36-map-route-line.png（ホバーで緑ルート＋ラベル）、route-38-map-active2.png（走行中の現在ルート）、route-34-map-final.png（範囲キャップ後の全体表示）。

### 項目15: 障害物は最初から避ける（主方式）＋止まった場合の再計算（予備）
- 主方式: 計画時点で道路セルの通行可否を地形サンプルで判定（道路上の壁・水没セルを除外）し、他車両は前後2円のキープアウトとして A* と経路検証の両方に織り込む。直行候補が塞がれた場合は失敗地点の横に迂回点（±5m/±9m）を置く候補も試す。
- 検証（専用コース）: 本線を2段壁で塞ぐ → 計画時点で壁セル3つが除外され（セル数630→627）、迂回車線経由のルート（道路ウェイポイント26個）を最初から選択し、再計画0回・停止なしで到着（route-24-wall-detour-arrived.png）。本線にトラックを横付け → セル数621、迂回候補で回避し再計画0回で到着。トラック中心・直下の道路セルへの発車は「他の車両」で正しく拒否。
- 予備: 走行中に新たに現れた障害物で実際に停止（4秒）した場合のみ、障害地点を禁止して再計画（最大5回）。迂回不能なら「障害物を避ける迂回路がなく到達できません」で終了。
- 検証（予備）: 森林地形の復路で再計画 #1〜#4 の後に終了メッセージを確認。村への初回アプローチ（水路で停止）でも再計画→迂回なし終了を確認。再計画ログの理由表示が自己の除外ディスクを「他の車両」と誤記する問題を修正（地形理由を優先表示）。

### 項目17: 構造物への自動運転
- computeDestinations に構造物候補を追加。バニラ構造物ロケート（ChunkGenerator.locateStructure、半径50チャンク、結果はサーバー再起動まで種類別キャッシュ）で最寄りを探索。対応: 村（タグ）・要塞・廃坑・ピリジャーの前哨基地・海底神殿・森の洋館・古代都市・試練の間（MANUAL.md に明記）。道路が届かない区間は地形直行、到着は中心座標の1.5m以内。
- 検証: 目的地一覧に構造物が表示されること（1回の実行で村・要塞・廃坑・前哨基地・古代都市・試練の間の6種を確認、海底神殿・森の洋館は探索範囲内に対象なし）。窪地の車両からは地形理由で正しく到達不能表示（項目11と整合）。村 (-416,160) へは水路を挟むため初回は予備再計画の末に未到達、水路に足場を造成した2回目で「到着しました: 構造物: 村」を確認（route-44-village-arrived.png、車両は中心から約1.5mで停止）。

### 項目18（担当分）: ステアリング追従の滑らかさ
- Pure-pursuit 化: 次ウェイポイントではなく速度依存の先行点（3〜10m先）を狙い、ヨー誤差に応じたイージングで旋回（目標角を超えない）。迂回コース（コーナー4箇所）を含む全検証走行でスタック・再計画イベントなく完走。なお改善前後での蛇行量の定量比較（A/B計測）は未実施であり、完走実績による確認に留まる。

### 回帰・監査
- 専用サーバー回帰: 最終JARで初期化・定義10件・ut list・正常停止（rc=0）を確認（266,904 bytes 版と 267,091 bytes 版の2回）。
- エンティティ監査 再実施29: 実コード一致 0 件（全29回 0 件）。
- JAR: 267,091 bytes / 70 classes（本セッション最終ビルド。並行セッション分を含むツリー全体の値）。
- 検証環境の注意: 検証中に他セッションのクライアントが同一セーブ（RouteTest）を開いていた可能性があり、一部ブロック変更が巻き戻る事象を観測した（壁の2段目消失など）。最終判定は同一セッション内で設置→確認→実行を連続して行い担保した。

## 改善セッション第2弾・Bチーム（描画・鍵・モデル担当）検証記録（2026-11-20）

検証環境: 隔離ディスプレイ :99、コピーワールド java/client-test/run-improve/（New World）。検証JARは本チームのビルド（manual-build.sh、ツリー全体＝並行するA/Cチーム分を含む）。スクリーンショットは screenshots/improve2-*。

### 項目1: 乗車中の視点ブレ（＋追加項目: 自動運転中の視点ヨー追従）
- 原因A（回転）: サーバー側の座席追従テレポートが毎tick「絶対角」でプレイヤーのヨー/ピッチを送り返していた（requestTeleport の回転は絶対指定）。マウスで視点を動かす途中、tick境界ごとに最新分の回転が最大1tick前の値へ巻き戻され、ブレ（ギザギザ）になっていた。マウスを動かさないと見えないため前回項目13の確認をすり抜けた。
- 原因B（位置）: ClientVehicleStore の補間が実時計ベースで、スナップショット到着直後に alpha が巻き戻り、車両描画位置が前後に揺れていた。
- 修正A: 追従テレポートを「位置=絶対、回転=相対（PositionFlag.X_ROT/Y_ROT + Δyaw）」に変更（VehicleManager.teleportRider）。プレイヤー自身のヨーはサーバーが一切上書きしない。自動運転中は車両のヨー変化量Δだけを相対回転として加算する（鉄道は InfraManager の再着座側が同じtickで実施＝二重加算なし。道路自動運転と連結の従車は VehicleManager 側が実施）。手動運転時はΔを加算しない（仕様どおり対象外）。
- 修正B: 補間を受信時刻ベースの再生時計に変更（ClientVehicleStore.advanceFrameClock、RiderViewSmoother から毎フレーム駆動）。再生時計は最新スナップショットを超えて進まず、到着時に後退しない。
- 検証（急行線の往復乗車、F3ヨー値読み取り）:
  - 直線区間（約230m・約30秒）: ヨーは -0.0 で完全に一定。ブレ・ドリフトなし（improve2-yaw-1〜4）。
  - 終端180°転回: 列車の進行角 +78.8° → -101.2°（Δ=-180°）に対し、プレイヤーのヨーも -0.0 → -180.0（Δ=-180°）と一致。相対オフセット -78.8° が転回前後で厳密に保存された（improve2-yaw-5, 6）。
  - 自由視点: 上記のオフセット -78.8°（進行方向から横を向いた状態）が往路・復路・転回を通して保持された。
  - マウスドラッグ（走行中）: ヨーがドラッグ方向へ変化し蓄積されることを確認（improve2-drag-1〜4）。ただし約1fps＋合成入力の取りこぼしにより単調増加の完全な系列は得られず、1回分の反転は入力取りこぼし/緩やかな路線曲率の交絡と判断。旧方式のような「tickごとに視点が巻き戻る」挙動は観測されなかった。
- 共有ファイルへの最小編集（申告）: UtCommands.boardNearest（拒否メッセージ伝播）、UltimateTransportation の ACTION_BOARD ハンドラ（同）、InfraManager の自動運転再着座（Δyaw相対テレポート化）。

### 項目2: 未紐付けの車両キーで乗車できる問題
- 再現（修正前JAR）: 新規スポーンした施錠中の city_car（a4b22bb8）について、正規キーを /clear（custom_data 部分一致）で除去し、未紐付けキー（/give で取得＝クリエイティブタブの素のキーと同一）のみ所持した状態で、右クリック乗車・/ut board の両方が成功した（improve2-before-boarded.png、チャット「乗車しました（座席 0）」）。なお /ut unlock は同状態で正しく拒否された。
- 原因: 鍵照合（UtBlocks.hasKey）自体は正しく、未紐付けキーは一致しない。しかし「乗車」経路（VehicleManager.board、/ut board、右クリック ACTION_BOARD）にロック判定が一切なく、ロックは運転入力と解錠にしか効いていなかった。
- 修正: board() 自体にゲートを追加（道路車両かつ施錠中かつ正規キー未所持なら拒否理由を返す）。呼び出し側2箇所は理由をプレイヤーへ表示するだけの最小変更。全乗車経路が単一の判定を通る。
- 検証（修正後JAR、同一車両・同一ワールド）:
  - 右クリック: アクションバーに赤字「施錠されています。対応する車両キーが必要です。」を表示し乗車せず（improve2-rc-refuse-1.png）。
  - /ut board: チャットに同メッセージで拒否（ログ 08:48:15 JST 相当）。
  - /ut key で正規キー再発行 → 右クリック乗車成功 → 施錠したままキー所持で運転も可能（約6m走行、improve2-drive-test.png）。
  - スポーン時のキー付与フローも従来どおり動作（freight_truck スポーンで確認）。

### 項目3: 車両の天井と視点
- 原因: city_car は定義高 1.5m・屋根約1.44m に対し、座席（0.5）＋バニラ立位目線（1.62）＝カメラ 2.12 で、屋根の完全に上から見ていた（improve2-before-boarded.png）。
- 修正（モデル）: city_car の屋根まわりを引き上げ（屋根パネル 1.40→1.70、ガラス帯・ピラー +0.16、天井ライナー 1.345→1.635、定義高 1.5→1.75）。プロポーションはセダン範囲内。
- 修正（視点）: 座席専用の「座り目線」を導入。車両形状から 座り目線 = 定義高 − 座席Y − 0.30（0.85〜1.62 にクランプ）をクライアント mixin（EntityEyeHeightMixin）でローカルプレイヤーのみに適用。カメラは Camera がキャッシュ値 getStandingEyeHeight() を読むため、getEyeHeight(pose) と getStandingEyeHeight() の両方へ注入（refmap に method_18381 / method_5751 を手動追加）。背の高い車両（バス/トラック/鉄道/フェリー）は 1.62 のまま不変。
- 検証:
  - city_car 運転席: ダッシュボード・フロントガラス・天井ライナーが同時に見える車内視点になった（improve2-car-cabin3.png / improve2-car-cabin4.png）。
  - city_bus 座席: 車内視点で天井に余裕（improve2-bus-seated.png）。立席: F3 実測で足元 68.75（＝車両y＋床0.75）、目線 70.37 ＜ 天井下面 70.57 でめり込みなし（improve2-bus-f3c.png）。前回残件の「立席で屋根にめり込む」は再現しなかった（壁際の至近視点と誤認しやすい点も併記）。
  - freight_truck 運転席: 天井ライナーが視界上部に見える車内視点（improve2-truck-seated2.png）。元々設計上の余裕（目線2.57＜下面約2.95）があり変更なし。
  - 残件（ cosmetic ）: 三人称では city_car 座席のプレイヤーモデル頭部が屋根上に見える（improve2-car-f5.png）。バニラ騎乗ポーズの頭頂は座席＋約1.55 で、完全に収めるには屋根約2.1m が必要となり車の比例を崩すため、一人称視点（報告された症状そのもの）の修正を優先し、モデル側は既知の見た目の制約として残した。

### 項目4: 作業中に見つけた問題
- ビルド競合: 並行チームと /tmp/utbuild・build/libs を共有するため、他チームのビルドと重なると JAR 組み立てが古い中間成果物を掴む場合がある（本チームの mixin 第2ハンドラが JAR に入らない事象で検出）。単独で再ビルドし、JAR 内クラスを javap で確認してから配置することで担保した。統合時は単独ビルド＋JAR内容確認を推奨。
- 検証中の副次観測: run-improve ワールドでループ線 e3d60ff9 の自動運転を OFF にした後、Central 25m 以内に鉄道車両がなく再 ON できなかった（他編成の運行・世界の状態変化によるもの。成果物への影響なし）。

### 回帰・監査（Bチーム）
- 専用サーバー回帰: 本チームのビルドで合格（boot OK、ut list / ut spawn commuter_train / ut list / stop、最終 rc=0）。定義は11件（Cチームのタクシー追加を含むツリー全体の値）。
- エンティティ監査（変更ファイルのみ再実施）: エンティティ生成・登録パターンの実コード一致 0 件。
- クライアント起動: 追加 mixin（EntityEyeHeightMixin、注入2点）込みで正常起動を確認（初回は refmap 未登録で起動失敗 → refmap 手動追記で解消、経緯は項目3に記載）。

## 改善セッション第2弾・Cチーム（タクシー＋スマホ）検証記録（2026-11-20）

検証環境: 隔離ディスプレイ :102、コピーワールド RouteTest（run-taxi）。検証用JARは自チームビルド（312,017 bytes / 87クラス相当）を run-taxi/mods に配置。ただしクライアント検証用コピーでは、Bチーム作業中の EntityEyeHeightMixin（当時、注入ターゲット不正でクライアントが起動時にクラッシュした）を **JARコピー内の mixins.json からのみ除外**した（共有ツリーは未変更。統合時はBチーム最終版での再確認が必要）。スクリーンショットは screenshots/taxi-*（00〜48）。

### ビルド・回帰
- manual-build.sh 成功（PhoneClient 修正版・PhoneItems 修正版を含む最終ビルド）。
- 専用サーバー回帰: 合格を3回確認（初期実装版／PhoneClient修正版／PhoneItems修正版、いずれも boot OK、定義11件（ut:taxi 追加）、"[UT] Registered smartphone item"、ut list / ut spawn commuter_train / stop、最終 rc=0）。
- エンティティ監査（自チーム新規ファイルのみ）: エンティティ生成・登録パターンの実コード一致 0 件。タクシー・呼び寄せ車両とも従来どおりサーバー側データ＋クライアント描画のみ。

### 項目1: タクシー
- 車種 ut:taxi を追加（city_car ベース、黄色ボディ＋白黒チェッカー帯＋屋根サイン（ライト連動で発光）。定義は VehicleDefinition と common/vehicle-definitions.json の両方。描画は VehicleRenderer.drawTaxi）。
- スマホからの配車（ワールドにタクシーが無い状態）: 新規タクシーが近傍の到達可能地点にスポーンし、約5秒で到着。「タクシーを手配しました」「タクシーが到着しました。乗車してください（鍵は不要です）」を確認（taxi-06〜09、黄色いタクシー＋屋根サインの外観も撮影）。
- /ut taxi コマンド: 待機中の既存タクシーが再利用され、約36mを走行して到着（9〜13秒、taxi-25/26）。プレイヤーが到達不能な斜面地点にいた1回は「タクシーが到着できませんでした: 障害物を避ける迂回路がなく到達できません」と理由付きで失敗（プランナーの正直な拒否として記録）。
- 乗車〜運行: 鍵なしで乗車可（タクシーは常時解錠）。乗車でセッションは IN_SERVICE に遷移（スマホ表示「タクシーに乗車中です」で確認）。通常の自動運転（/ut drive point）で3回運行（到着、障害物迂回、近傍フォールバック到着を含む）。/ut leave で降車すると「タクシーの乗車が終わりました。タクシーはこの場所で待機しています。」が出てセッション終了、タクシーはその場で待機し次の配車に再利用可能（スマホ表示「待機中のタクシー: 1台」）。
- 待ち時間タイムアウト: 到着後に乗車しないと300秒でセッションが自動取消され、通知が残ることを2回確認（08:08、08:31 のお知らせ欄）。
- 無人運転の仕組み: RoadDriveManager は運転席着席が前提のため、新規 RemoteDriveManager が公開メソッド planPreviews でルート計算を再利用し、有人自動運転と同じ純追従操舵で throttle/brake/yaw を書く。終了条件は到着・計画失敗・バッテリー切れ・他者の乗車・有人自動運転への引き継ぎ・車両消滅。

### 項目2: スマホ
- アイテム ut:smartphone（PhoneItems で登録、UT クリエイティブタブ所属。入手は /ut phone、/give、クリエイティブ）。手持ち描画とホットバーアイコンを確認（taxi-03）。
- 右クリックで PhoneDataPayload（S2C）を受けて画面が開く（サーバー権威・ペイロード駆動。マルチでも動く形で、クライアント専用ハックなし）。3タブ（タクシー／車両管理／お知らせ）の表示と切替を確認（taxi-04、taxi-28、taxi-41、taxi-43）。
- 車両管理: 鍵を持つ道路車両9台を距離順に表示（車種・距離・バッテリー%・施錠/解錠状態・移動中表示、表示上限6台＋「ほか N 台」）。解錠操作は成功（「解錠しました: city_car」、ラベルが施錠に反転、taxi-29）。
- 呼び寄せ: 成功1件（7m、自車が (-22.0, 43.0) → (-16.5, 40.9) まで自走してプレイヤーの隣に停止、バッテリー 100%→99%、「車両が到着しました: city_car」、taxi-41/42）。失敗3件はいずれも開始直後に道路物理の車両重なり／段差チェックに阻まれて動けず、再計画2回の末に理由付きで終了（「車両の呼び寄せが終了しました: city_car（障害物を避ける迂回路がなく到達できません）」）。発生条件は、スポーン直後にタクシーと車体が重なる配置（中心間3.4m）や、他車両・地形に囲まれた停車位置。隣接車両を退けると同一車両・同一開始位置でも成功した。
- お知らせ: 通知履歴（配車・到着・呼び寄せ開始/到着・配車タイムアウト等、時刻付き、最大30件）が表示されることを確認（taxi-43、5件表示）。有人自動運転の開始・到着・到達不能は PhoneService.recordDriveStart と1秒ウォッチャーで記録する実装（本検証ではタクシー／呼び寄せ分の表示を確認。充電完了通知はウォッチャー実装済みだが、本検証では充電完了までの観測は未実施＝未検証）。

### 項目3: 検証中に見つけた自チームのバグと修正
- バグ1（修正済み）: PhoneClient が全ての応答ペイロードで画面を新規に開くため、画面を閉じた後に届いた応答（配車結果など）でスマホが勝手に再オープンし、チャット入力を奪っていた。アイテム使用で送った refresh への応答でのみ開き、開いている間はタブを保って差し替えるよう修正（PhoneClient.openRequested）。修正後は再オープンが起きないことを確認。
- バグ2（修正済み・重大）: PhoneItems の ItemGroupEvents.modifyEntriesEvent の entries.add(Item) が、本ビルド環境ではクリエイティブインベントリを開いた瞬間に NoSuchMethodError でクライアントをクラッシュさせた（crash-2026-11-20_08.32.59-client.txt、PhoneItems.java:42）。既存アイテムと同じく UtBlocks のグループビルダーの entries コールバックへ1行追加する方式に変更。修正後はインベントリが開き、検索 "Smart" でスマホが1件表示されることを確認（taxi-46〜48）。
- 観測（製品バグではない）: 検証中、並行チームの負荷で統合サーバーが数秒〜十数秒遅延し（Can't keep up 警告多数）、短いクリック／キー入力が頻繁に取りこぼされた（長押しで回避）。また自クライアントが1回無言で終了し、ワールド状態が前回セーブへ巻き戻った（クラッシュレポートなし。他チーム並行負荷下の環境要因と判断し、製品起因とはしていない）。

### 既存ファイルへの最小編集（申告）
- VehicleDefinition.java: ut:taxi 定義を追加。common/vehicle-definitions.json: taxi を追加（計11車種）。
- VehicleRenderer.java: drawRoad に ut:taxi 分岐（3行）＋ drawTaxi メソッド追加。
- UltimateTransportation.java: PhoneItems.register、PhoneDataPayload/PhoneActionPayload の登録と受信（PhoneService.handleAction）、DriveGo 受信への recordDriveStart フック、tick への RemoteDriveManager/TaxiService/PhoneService.tickWatchers 追加、SERVER_STOPPED での各クリア。
- UltimateTransportationClient.java: PhoneClient.register() を1行追加（右クリック乗車より前に登録し、スマホ所持時はスマホを優先）。
- UtCommands.java: /ut taxi、/ut phone の追加とヘルプ2行、driveGo/drivePoint への recordDriveStart フック。
- UtBlocks.java: クリエイティブグループの entries にスマホを1行追加（バグ2の修正）。
- lang ja_jp / en_us: スマートフォンの訳語を追加。
- Aチーム担当ファイル（RoadDriveManager、DestinationMapScreen、drive系ペイロード）は直接編集していない（公開メソッド planPreviews 等を利用）。

### 未了・制約（正直な記録）
- 配車セッションと通知履歴はランタイムのみ保持（ワールド再読み込みで消える。車両自体は従来どおり永続化される）。
- 迎車の目標は「呼び出し時点のプレイヤー位置」。呼び出し後にプレイヤーが移動しても追随しない。
- 降車後のタクシーはその場で待機する（最寄りの駐車ブロックへ自動で戻る動作は未実装）。
- 呼び寄せ／迎車は、開始位置が他車両と重なっていたり地形・他車両に囲まれていると、道路物理に阻まれて動けないことがある（理由は表示される）。有人運転で一度動かせる場所では問題ない。
- スマホの「やり取り」は通知履歴が土台まで。プレイヤー間メッセージ送受信、タクシーの料金・目的地の事前指定、複数台の同時配車管理などは未実装（MANUAL に今後の拡張として記載）。
- 充電完了通知の実地確認は未了（ウォッチャー実装のみ）。
- 検証用JARの mixins 除外については冒頭の注記のとおり（統合時の最終JARではBチームの mixin 込みで再確認が必要）。

## 改善セッション第2弾 Aチーム（自動運転）検証記録（2026-11-20）

検証環境: 隔離ディスプレイ :101、コピーワールド Route2Test（run-a）。編集は `java/src/main/java/dev/ut/road/RoadDriveManager.java` のみ（他チームのファイルは未編集。検証用に client-test/drive-route2.sh と start-route2-client.sh、run-a コピーを追加）。公開API（isDriving / activeRoutePoints / planPreviews / Destination / PlanResult の形）は変更していない。検証中のデバッグ出力（[UT-DBG]）は最終ビルド前に除去済み。エンティティ生成コードの追加なし（grep 0件）。

### 項目1: 自動運転の最高速巡航
- 変更: 固定上限（道路9.0 / 道路外6.5 m/s、スロットル0.75）を廃止し、車両固有の最高速度を目標に、カーブ曲率（転回レート45°/s×0.9）・最終アプローチ制動曲線・前方車両近接（5 m/s）・方位誤差大のときだけ減速する制御に変更。あわせて駆動統計（距離・最高速度・平均速度・再計画回数）を終了時にログ出力（[UT] drive summary）。
- 実測（city_car、最高速度27.8 m/s）: 547m直線ランで maxSpeed=27.20 m/s（設計最高速度の98%）を記録。制動余裕拡大後（下記バグ修正参照）は 370mラン maxSpeed=24.49 / 320mラン 24.83 / 282mラン 23.53、いずれも再計画0回でクリーン到着。ピーク速度はラン長に依存する（加速曲線と制動曲線の交点で決まるため、短いランでは低くなる）。旧制御の上限9.0 m/sとの比較で大幅な改善を確認。
- 注記: avgSpeed は壁時計ベースで、この検証環境のティック遅延（サーバーが実時間より遅れる）で低く出る。maxSpeed はティック物理ベースで信頼できる。

### 項目5（走行中に発見したバグ）: 最終アプローチのオーバーシュート
- 症状: 最高速域（約26 m/s）からの接近で目的地を約27m行き過ぎ、テスト平台の端から落下して走行終了するケースを確認（西向き320mラン）。
- 原因: 制動曲線（0.45×brakeDeceleration）が実制動力（約6 m/s²＋抗力）に対して余裕不足で、リミッタが曲線を越えてから制動を始めるため止まり切れなかった。
- 修正: 制動曲線を 0.32×brakeDeceleration に広げ、残距離から「減速中に進む距離（0.6×現在速度）」を差し引いて評価。制動ゲインも 0.22→0.3、作動閾値 -0.8→-0.5 に強化。
- 再検証: 修正前は失敗した西向き320mラン（目的地 -780, 212）が maxSpeed=24.83・再計画0回で到着。以後の全ランでオーバーシュートなし。

### 項目2: 地形「到達不能」の誤判定修正
- 変更1（落下のモデル化）: 計画チェッカーは物理と同じサンプリング窓（+2/−16m）で地面なし区間が8サンプル（6m）続くと拒否していたが、実物理は落下（14 m/s）して地面が戻れば走行を続ける。チェッカーに probeLanding（約70m下まで段階探索）を追加し、着地点が固形ならそこから検査継続、水なら水没として拒否、約70m探しても何もなければ「地面なし」拒否に変更。目的地自体が窓外の場合も着地探査で判定（谷底の目的地は可、水上・空中は拒否）。
- 変更2（地形グリッド候補）: 直行・±5/±9m迂回が全滅しても諦めず、2mセル地形グリッド上のA*（水・立入禁止セル回避、セル間段差≤2.4m、未知セルはコスト増で通行可）で迂回路を探索し、最終判定は従来どおり厳密チェッカーで担保する候補を追加。
- 実証（谷コース）: 平台（上面90）から17m下の床（73）へ落ち、1m段差ランプを登って対岸へ渡る全長114.6mの横断が、計画 len=114.6・再計画0回・到着で成功。旧ルールでは落下区間（12m幅＝16サンプル連続の地面なし）で「地面のない区間」として拒否されるケース（旧コードの数値条件からも明らか）。
- 実証（池迂回）: 60×60mの池を挟む110mの移動が、当初は計画ボックス不足と地形A*の対角コーナー切りで失敗（下記バグ参照）。修正後は計画 reachable・走行125.5m（迂回分だけ直線より長い）・再計画0回・到着。
- 正しく拒否されるケースも確認: 壁で完全包囲された内部からの発進（フォールバックも全滅し理由付き拒否、項目2c相当）、池の中央（水没→フォールバック対象）、丘の中の目的地（走行中の再計画でも拒否しフォールバックへ）。
- 知見: 村のような柵・家屋が多い環境では、チェッカーが柵（衝突高さ約1.5m）等で候補を落としやすく、到達可能なはずの近傍点まで落ちることがある（項目3の村ケース参照）。実物理との完全一致には柵等の低障害物の扱いが今後の課題。

### 項目5（計画中に発見したバグ）: 地形迂回の失敗2件
- (a) 計画ボックスのマージン不足: 開始↔目的地の矩形＋±28m固定では、幅60mの池がボックス幅を埋めて迂回路が箱の外になり探索不能だった。マージンを距離適応（28＋0.35×距離、上限160）に変更（planRoute / findFallback 双方）。
- (b) 地形A*の対角コーナー切り: 対角ステップが隣接する水セルの角を掠め、ウェイポイント簡略化（方向転換点＋約10m毎）の弦が池の角を切って厳密チェッカーに正しく弾かれていた。対角ステップに両直交隣接セルの通行可能性を必須化し、ウェイポイントは全セル中心を保持するよう変更。

### 項目3: 到達不能時は近くの行ける地点まで走る
- 実装: 計画拒否時に即終了せず、(1) 目的地近傍の駐車ブロック（駐車目的地のみ、48m以内・最大4件）、(2) 目的地周囲の拡大リング（半径3/6/10/16/24/36m、固形地面のみ）上の到達可能点、(3) 直行ルートの失敗地点の3m手前（pullback）の順に代替地点を探索し、「目的地には到達できないため、近くの地点まで行きます: <目的地>（元の目的地から約N mの地点まで）」と明示して発進する。走行中に再計画が尽きた場合も同じ探索で走行中の目的地を差し替える（1走行あたり最大2回）。周囲ごと到達不能な場合のみ従来どおり理由付きで拒否。
- 実証（座標指定）: 谷コースの未修復ランプ区間で計画が失敗した際、失敗地点手前まで走行して到着（約57m手前）。池の中央を指定した際は半径36mリングの岸辺まで走行し到着（メッセージ「約36 mの地点まで」）。
- 実証（駐車ブロック）: 壁で包囲した駐車ブロックを指定 → 隣の駐車ブロック（10m先）が代替に選ばれ、メッセージ表示のうえ整列停止で到着。
- 実証（構造物）: 村の中心を壁で包囲し、村を指定 → フォールバックは動作しメッセージも表示されたが、村の家屋・柵でリング候補が軒並み計画失敗し、東西どちらの接近でも pullback（目的地まで33.2m）が代替地点になった。到着は確認。近傍点の「近さ」は地形の混雑度に依存する。
- 実証（完全包囲の拒否）: 壁ボックス内部の車から外部を指定 → 計画・フォールバックとも全滅し、「自動運転を開始できません: …到達不能です（経路の途中に登れない段差・壁があります）」と理由付きで発進しなかった。

### 項目4: ルート計算の最適化
- 変更: 道路A*を方向認識型に変更（8方向、対角のコーナー切り防止、方向転換ペナルティ+0.45、ユークリッド距離コスト×道路係数1.15）。経路の直線区間は見通しショートカット（0.75m刻みで道路セル近傍を確認）で圧縮。地形A*は項目2(b)のとおり。
- 動作確認: 317.6mの直線道路ルートで roadPts=2（開始・終了のみに圧縮）を確認。池迂回では迂回路の選択そのものが可能になった。
- 未了: 階段状（ジグザグ）道路コースでの新旧A*のルート長・所要時間の実測比較は未実施（コース構築と旧方式フラグ（-Dut.legacyAstar=true、既定OFFの計測用足場として残置）での再起動比較まで至らなかった）。ルート長の改善幅は数値未検証。

### その他
- 計画時間: 適応ボックス拡大により長距離計画は重くなった（114mの谷横断で totalMs=1596（うち地形グリッド構築を含む scanMs=1513）、混雑時の値。通常PCでは大幅に速い見込みだが未計測）。
- 専用サーバー回帰（run-server-test.py）: 最終JARで合格（boot OK、コマンド実行、正常停止 rc=0）。
- 検証中に遭遇した環境要因（自チームのバグではない）: サービス再起動で xdotool 等のシステムパッケージが消えたため、AWT Robot 製の入力ヘルパー（~/tools/X.java）に切り替えて継続。ワールドは再起動・kill のたびに直近セーブへ巻き戻ることがあり、車両位置が戻ったケースがあった（コース自体はセーブ済みで再検証済み）。

## 改善セッション第2弾 修正チーム（頭のめり込み）記録（事後復元）

注記: 本セクションは、担当チームが実装と検証撮影を終えた後に最終報告・記録を書かずに終了したため、事後整理担当がディスク上の証跡（共有ツリーのコード、隔離コピー ~/ut-fix2-project、隔離サーバー ~/ut-fix2-server のログ、screenshots/fix2-*.png 全60枚）から復元して追記したものである。推測で「検証済み」にしていない。

### 担当範囲
- Bチームが一人称視点では修正済みだった「車の天井がプレイヤーより低い問題」の残件：三人称視点で座席のプレイヤーモデルの頭が city_car の屋根の上に突き出る問題の解消。
- 同様の問題を抱えていた ut:taxi（Cチームの drawTaxi が旧1.5m形状のコピーで、共有ライナー（当時下面1.635相当）がタクシー屋根を突き抜けていた）の是正と、定義高さの統一（Bチームからの引き継ぎ事項）。
- city_bus / freight_truck の三人称座席の確認（問題があれば修正）。
- 一人称の車内視界（Bチーム整備済み）と車内歩行・起立を壊さないこと。

### 実装内容（共有ツリーのコードで確認）
- VehicleDefinition.java: city_car / ut:taxi の height を両方とも 2.38 に統一（Bチーム時点では city_car 1.75、taxi は JSON 側 1.5 のままだった）。両車種とも全座席のオフセット y を 0.3 に設定。common/vehicle-definitions.json も両車種 height=2.38 に統一済み。
- VehicleRenderer.drawCar: キャビンを引き上げ。側面ガラス帯は中心 y=1.59・高さ1.36（0.91–2.27）、ルーフレール y=2.275、屋根パネル中心 y=2.32（2.275–2.365）。フロント/リアガラスも新形状に追随。
- VehicleRenderer.drawCarInterior: 天井ライナーを中心 y=2.27（下面 2.25）に引き上げ、床上面は 0.25（起立クランプ床＝最低座席 0.3 − 0.05 に追随）。コード内コメントに「ライナー下面 2.25 は座席頭頂（約2.20、F5確認で座席+約1.90 と実測）をクリアする」と記録されている。
- VehicleRenderer.drawTaxi: 幾何を drawCar と完全同一に書き換え（黄色塗装・チェッカー帯は維持）。屋根サインは新屋根の上に再配置（台座 2.365–2.445、サイン中心 y=2.53。旧形状ではサインが低い屋根の上に浮いていた）。経緯は drawTaxi 冒頭のコメントにも明記されている。
- 座り目線への影響: EntityEyeHeightMixin の式（定義高 − 座席Y − 0.30、0.85–1.62 にクランプ）により、city_car / taxi の座り目線は相対 1.62（座席 0.3 からの絶対高 約1.92）となり、ライナー下面 2.25 より下に収まる（コードからの算出）。
- city_bus（高さ 3.0、座席 y=0.8）/ freight_truck（高さ 3.2、座席 y=0.95）は定義・描画とも変更なし。寸法上、座席頭頂が屋根に達しないため確認のみで足りると判断されたもの。
- 変更は定義値と描画形状のみで、エンティティ生成コードの追加はない（コード確認。エンティティ不使用条件に影響なし）。

### 証跡で裏付けられる検証結果
- 三人称での頭の収まり: fix2-10-car-f5.png（city_car、後方視点）および fix2-31-taxi-cyc1.png（タクシー）で、座席のプレイヤーの頭が屋根の内側に収まっていることを親担当が目視確認済み。fix2-16-car-f1.png でもガラス越しに座席内の姿が見え、屋根の上に頭は出ていない。
- 乗車サイクル: fix2-31-* シリーズで car / bus / taxi / truck の boarded ＋ cyc1–cyc3（乗降の繰り返し）を撮影。バス・トラックは前面からの撮影で、屋根の上に突き出しは見られない。
- 車内起立の維持: fix2-31-car-stand.png で、起立したプレイヤーが後部ガラス越しに見え、頭が屋根の内側に収まっていることと、起立メッセージ（「立ち上がりました。車内を歩けます…」）の表示を確認。屋根引き上げ後も車内起立・歩行が機能している。
- 専用サーバー起動（隔離環境）: ~/ut-fix2-server/server-fix2.log によれば、自チームビルドの JAR（332,796 bytes）で起動成功、「[UT] Vehicle manager ready; 11 definitions loaded」、`ut list` 実行、正常停止（全ディメンションのチャンク保存完了）まで確認できる。

### 未検証のまま残る点
- 共有ツリーに対する専用サーバー回帰（java/server-test/run-server-test.py）は、事後整理の時点で他チーム（メッセージ担当・追加改善担当）が使用中だったため未実施。統合時に実施すること（隔離サーバーでの起動確認は上記のとおり実施済み）。
- 一人称視界: コード上は目線がライナー下面より下に収まり、fix2-11-car-f5rear.png で車内からガラス越しに外が見えることは確認できる。ただし Bチームの improve2-car-cabin3/4 と同じ構図（ダッシュボード＋フロントガラス＋ライナーの同時表示）での撮り直しは証跡に無く、この意味での一人称視界の再確認は未実施。
- freight_truck 運転席の三人称側面ショットは証跡に無く、トラックについては前面ショットと「定義変更なし」の寸法判断に留まる。
- fix2-16-car-f1.png の屋根付近に見える小さな茶色の形状が背景要素かどうかは判別できなかった（主要証跡 fix2-10 / fix2-31 には影響しない）。

### 証跡一覧
- screenshots/fix2-*.png 全60枚（fix2-00〜fix2-31。うち fix2-31-* は4車種の乗車サイクル一式、fix2-31-car-stand は車内起立）。
- ~/ut-fix2-server/server-fix2.log（隔離サーバーの起動・停止ログ）、~/ut-fix2-project（隔離コピー。VehicleDefinition.java と VehicleRenderer.java は共有ツリーと一致＝変更が共有ツリーに入っていることの裏付け）。

## 改善セッション第2弾・追加担当（スマホのメッセージ機能）検証記録（2026-11-20）

### 実装
- スマホ（ut:smartphone）に4タブ目「メッセージ」を追加。宛先はオンラインプレイヤー一覧＋会話履歴のある相手（オフラインでも名前表示・送信可）。会話はスレッド形式（送信者名・時刻HH:mm・本文、自分の発言は水色）。入力欄（最大200文字）＋送信ボタン／Enterキー送信。
- サーバー権威方式: 専用S2Cペイロード `phone_chat_data`（相手一覧・スレッド要約・開いている会話の全発言・未読数）を PhoneDataPayload の直前に送り、クライアントは両者を組で保持。C2Sは既存 PhoneActionPayload に `open_thread` / `send_message` アクションと text フィールドを追加。
- 通知: 受信時はお知らせタブ（NotifyLog）へ「〜さんからメッセージが届きました」を必須追加（オフラインでも保持）。オンライン中はチャット欄にも通知し、スマホデータを即時プッシュ。未読はタブ名「(N)」とスレッド行の金色「未読N」バッジで表示。開いている会話への着信は即既読。
- 永続化: 新規 `MessagePersistentState`（キー ultimate_transportation_messages、オーバーワールドの PersistentState、Codec方式は VehiclePersistentState と同型）で会話履歴・既読位置・既知プレイヤー名をワールドセーブに保存。再起動・再ログイン後も残る。1スレッド最新100件、1件200文字まで。
- 新規ファイル: phone/MessageStore.java、phone/MessagePersistentState.java、phone/PhoneChatDataPayload.java。変更: phone/PhoneActionPayload.java、phone/PhoneService.java、client/phone/PhoneClient.java、client/phone/PhoneScreen.java、UltimateTransportation.java（登録のみ）。road/・render/・車両定義には未接触。エンティティ不使用（後述監査0件）。

### ビルドと回帰
- 隔離ビルド（UT_BUILD_WORK=~/.utbuild-msg）: javac OK。最終ビルド（未読バグ修正後）: 97 classes、JAR 337,505 bytes、MD5 ba10737c40403d62a439c47dfe5ce34d。
- 専用サーバー回帰（run-server-test.py）: 修正前JAR・修正後JARの両方で合格（boot OK、[UT] Registered smartphone item、定義11件ロード、ut list 実行、正常停止 rc=0）。

### マルチプレイ実証（プロトコルレベル、セッション8方式の拡張）
- グラフィカルMPは従来どおり不可のため、Pythonプロトコルクライアント（pyprobe_msg.py）2体（MsgAlice / MsgBob）を専用サーバー（ポート25566、隔離ディレクトリ server-test-msg）へ同時接続して実証した。接続には現在のFabricハンドシェイク（legacy minecraft:register でのチャンネル広告→レジストリ同期88,261 bytes受信→sync/complete応答→c:version交渉（実バイト 0101）→c:register の play 相交換）が必要で、プローブ側で再現した（グラフィカルクライアントの参加可否とは無関係の、プローブ側の事情）。
- 実証できた項目（2026-11-20 19:46 JST、プローブログ時刻 10:46 UTC）:
  - Alice のスマホデータに Bob が相手一覧に表示（サーバー側UUIDで識別）。
  - Alice→Bob 送信「こんにちは、テスト送信です」: Alice の開いている会話に自分の発言として即時表示。Bob 側にチャット通知（packet内で検出）＋スマホデータの即時プッシュ（スレッド要約＝本文プレビュー、未読1）。
  - Bob が会話を開く: 発言が相手発言（mine=False）として表示され、未読 1→0。
  - Bob→Alice 返信「返信です、届いています」: Alice の開いている会話へライブ配信され、履歴2件が時系列で揃う。
  - 永続化: サーバーを完全再起動後、Bob が再接続すると会話履歴2件と相手名（Alice はオフライン）が保持されていた（再起動後の確認 11:00 UTC）。
- 検証中に発見した自チームのバグ1件: 開いている会話に届いたメッセージの未読が1に残る（MessageStore.send の既読条件で比較対象を取り違え）。修正後に再検証し、開いたままの会話への3通目着信で未読0になることを確認（11:02 UTC）。
- スクリーンショット（SP、ディスプレイ :104、コピーワールド run-msg）: msg-04-phone.png（スマホ画面・4タブ表示）、msg-05-messages-tab.png（メッセージタブの空状態文言）。SPでは相手がいないため一覧は空表示が正しい挙動で、送受信そのものは上記プロトコル実証で担保した。

### エンティティ監査（変更・新規ファイル対象）
- 検査1パターン（spawnEntity / EntityType. / ArmorStand / Display系 / Minecart / registerEntity / summon等）: 実コード一致 0 件（一致は既存の「車両呼び寄せ（summon）」機能名とコメントのみ）。
- "entity" 出現: UltimateTransportation.java の既存の禁止宣言コメントと初期化ログのみ。新規ファイルの一致は ServerPlayerEntity（プレイヤー本人）と getEntityPos()（座標アクセサ）のみ。

### 制約・未了
- グラフィカルクライアント同士のMPでの見た目の確認は未実施（この環境の制約。プロトコルレベルでは送受信・通知・未読・永続化まで実証済み）。
- 受信時のサウンド通知は未実装（仕様外）。開いている会話の状態はランタイムのみ（履歴自体は永続化）。
- 検証用に作成した server-test-msg/ ディレクトリと run-msg/ ワールドコピーは検証専用の複製であり、成果物ではない。共有の server-test/mods のJARは検証後に作業前の状態へ復元済み。最終JARの確定は統合側の単独ビルドに委ねる。

## 改善セッション第2弾・追加担当（簡単運転: ブロック名／駐車アシスト／簡単降車／spawn接頭辞）検証記録（2026-11-20）

検証環境: 隔離ディスプレイ :105、専用ワールドコピー run-easy（RouteTest のコピー。検証用にUT永続状態のみ初期化し地形・道路・駅は流用）、lang=ja_jp、描画距離3に軽量化。入力は途中VM再起動で xdotool が消失したため AWT Robot 製ヘルパー（client-test/Drive.java）に切替えて継続。検証JAR: 337,350 bytes / 97 classes / MD5 df27f1fc7f2b12b665007e116bc01f70（自前ワーク ~/.utbuild-easy で単独ビルド。最終確定値は統合側）。

### 項目1: ブロック名がID表示になる問題
- **再現（修正前JAR）**: UTタブで道路・駐車・充電器ブロックにホバーすると、ツールチップが翻訳キーそのまま `item.ultimate_transportation.road_block` / `.parking_block` / `.charger_block` と表示された（easy-26-name-road.png 相当の修正前ショット: easy-26/27/28-name-*.png）。
- **原因**: MC 1.21.11 のブロックアイテム名解決は `item.<ns>.<path>` を引くが、lang には `block.` 側しか無かった。車両キー・スマートフォンは `item.` 側があり正常（棚卸し: 登録ブロック3・アイテム2・アイテムグループ・サウンド字幕4キー全て確認、欠落はこの3件のみ）。
- **修正**: ja_jp / en_us 両langに `item.ultimate_transportation.{road_block,parking_block,charger_block}` を追加（各21キー）。
- **修正後検証**: UTタブで全5アイテムのツールチップが日本語表示（道路ブロック easy-35-road-fixed.png／駐車ブロック easy-36-parking-fixed.png／充電器ブロック easy-37-charger-fixed.png／車両キー easy-38-key-fixed.png／スマートフォン easy-39-phone-fixed.png）。車両キーはホットバー選択時の名前表示でも「車両キー（city_bus）」と確認（easy-20-name-slot2-1.png）。

### 項目2: 駐車アシスト
- 実装: VehicleManager 内のサーバー側低速コントローラ。Bキー（VehicleActionPayload.ACTION_PARK_ASSIST）→ 最寄り駐車ブロック（半径16、充電器つき優先＝tryCharge と同一の充電器判定を共有ヘルパー化）を目標に、方向転換→最大2.8 m/sで接近→中心へスナップ停車。解除条件: 手動入力（入力レシーバで自動運転と同方式）、降車、/ut stop、自動運転開始、障害物停止（スロットル中40tick静止）、30秒タイムアウト。
- **成功実証**: city_car（バッテリー20%に設定）から約7m先の充電器つき駐車ブロックへアシスト実行→「駐車ブロックに停車しました。停車中に充電されます。」、停車位置は /ut list でブロック中心と完全一致 (-417.5, 63.0, 160.5)、その後バッテリー 20%→100%（充電開始・完了を実測）。
- **障害物中止**: 進路に他車両が重なる配置では「障害物のため駐車ブロックに近づけませんでした」と表示して解除（2回再現）。無理押ししない設計どおり。
- **手動解除**: アシスト走行中に W 入力→「手動操作のため駐車アシストを解除しました。」を確認（短いタップでは低fpsで拾われなかったため長押しで実施）。
- **既存仕様への非干渉**: 自動運転（RoadDriveManager）・EV充電ルールは無変更（充電は従来ルールがそのまま発火）。アシスト開始時に自動運転側とは排他（drive開始時にアシスト解除、タクシー運行中は開始不可）。

### 項目3: 簡単な降車
- 実装: VehicleManager.disembarkToGround — 降車前に車両の右・左・前・後（車幅/2+1.2m、車長/2+1.2m）の候補を走査し、頭上2ブロック空き＋足場あり＋溶岩でない最初の地点に着地（水中は水面）。見つからなければ降車しない。/ut leave も同経路に変更。クライアントは V キー（VehicleActionPayload.ACTION_LEAVE）と、座席着席中のスニークタップで送信。
- **キー選定の経緯**: 当初 L（降車）/ P（駐車アシスト）で実装したが、L=進捗画面・P=ソーシャル画面とバニラ競合し、画面にキーを食われて発火しないことを実機で確認（easy-46/47）。デフォルトをバニラ未使用の **V（降車）/ B（駐車アシスト）** に変更。プロファイルに保存済みバインドがある場合はそちらが優先される（通常のキー設定仕様）。options.txt にゲーム自身が `leave:key.keyboard.v` / `park_assist:key.keyboard.b` と記録したことでデフォルト確定を裏付け。
- **検証**: スニーク降車で city_car の横の地面に着地＋アクションバー「降車しました（ut:city_car）」（easy-48-sneak-leave.png）。通勤電車でもスニーク降車し車両横に着地（easy-50-train-leave.png）。/ut leave は「Disembarked from ut:city_car.」＋安全位置着地（easy-49-cmd-leave.png）。Vキー降車は F3 座標で着地位置を確認（easy-52-v-leave.png / easy-53-f3pos.png）。
- 未検証: 立席状態からのキー降車（コードは同一経路）、飛行中・航行中の「安全な場所なし→降車しない」分岐、マルチプレイでの他人の降車位置。

### 項目4: `/ut spawn ut:city_car` の接頭辞対応
- **原因**: spawn の引数が StringArgumentType.word() で `:` を含む入力をパーサが拒否していた（ハンドラ側の正規化は既存だったが到達不能）。
- **修正**: greedyString() に変更し、受け取り時に trim。既存の正規化（接頭辞なし→ ut: を補完、付き→そのまま解決、他名前空間は解決失敗として正直にエラー）で両形式が同一車種に解決。
- **棚卸し**: IDを受け取る引数は spawn のみ。他は uuid（string()、コロン無し）、駅キー（word()、名前空間IDではない）、数値引数のみで変更不要と確認。
- **検証**: ゲーム内で `/ut spawn ut:city_car` 成功・`/ut spawn city_car` 成功（両方ともキー付与メッセージ付き、/ut list に2台表示、easy-14-spawn-both.png）。最終JARでも `/ut spawn ut:tram` 成功を確認。専用サーバー回帰（server-test-easy 複製）でもコンソールから `ut spawn ut:city_car` / `ut spawn ut:tram` を投入しパースエラー無し・正常終了 rc=0。

### 回帰・監査
- 専用サーバー回帰（server-test-easy、最終JAR）: 起動OK・11定義ロード・ut list 正常・クリーン停止 rc=0（初回は混雑のため起動477s、最終JAR分は別途実施）。
- 変更ファイルのエンティティ監査: VehicleManager / UtCommands / UltimateTransportation / VehicleActionPayload / UltimateTransportationClient の5ファイルでスポーン系パターン 0 件。
- 環境事故の記録: 検証中にVM再起動が2回あり、xdotool・libXtst 等の apt パッケージが消失（libXtst は .deb を直接取得して復旧、入力は Robot 製ヘルパーに切替）。他チームのプロセスは kill していない（自クライアントの終了は cwd 一致で特定して実施）。

### 担当外ファイルの編集（申告）
- `network/VehicleActionPayload.java`: アクション定数 ACTION_LEAVE=3 / ACTION_PARK_ASSIST=4 を末尾追加のみ。
- `UltimateTransportation.java`（メインクラス）: DriveGo 受信でアシスト解除、入力受信でアシスト手動解除、アクション受信に LEAVE / PARK_ASSIST の2ケース追加。
- `command/UtCommands.java`: spawn 引数の型変更＋trim、ヘルプ文（leave 行と駐車アシスト行）の追記。
- road/RoadDriveManager.java・drive系ペイロード・render/VehicleRenderer.java・車両定義・phone/ パッケージは**無変更**（利用のみ）。

## 改善セッション第2弾・タクシー改善担当（2026-11-20 21:17 JST）

### 実装
- `phone/TaxiService.java`: セッションに行き先リスト・選択中行き先・走行中フラグを追加。到着時と走行終了時（到着/失敗/停止いずれも）に `RoadDriveManager.computeDestinations` で行き先を再計算し、選択をリセット。`chooseDestination` / `startRide`（行き先未指定時は「行き先が指定されていません。先にスマホで行き先を選んでください。」で発進拒否）/ `destinationsFor` / `sessionTaxi` 等のAPIを追加。RoadDriveManager.java は無変更（公開APIのみ使用）。
- `phone/PhoneDataPayload.java`: `TaxiDestEntry`（ラベル/距離/選択中）レコードと行き先リスト・選択中ラベルのフィールドを追加。
- `phone/PhoneService.java`: データ構築で行き先（最大24件、タクシーからの距離付き）を配信。新アクション `taxi_dest`（行き先選択）を受付し、結果をチャット返信。
- スマホ `client/phone/PhoneScreen.java`（タクシータブ）: 状態表示の下に「行き先：…」行と行き先一覧（1ページ4件、前へ/次へページング、各行に選択ボタン、選択中は金色＋「選択中」で無効化）を追加。呼び出し/キャンセルボタンは下段へ移動。
- 発進キー: `client/UltimateTransportationClient.java` に新規キーバインド `key.ultimate_transportation.taxi_start`（既定 H、ja名「タクシー発進（0.5秒長押し）」）を追加。乗車中のみ有効で、5tickでアクションバーに「そのまま長押しでタクシーが発進します…」、10tick（0.5秒）で `VehicleActionPayload.ACTION_TAXI_START` を送信（X長押しと同じカウンタ方式）。サーバー側 `UltimateTransportation.java` で `TaxiService.startRide` を実行。
- タクシー乗車中の操作ロック（サーバー権威＋クライアント表示）:
  - `UltimateTransportation.java`: VehicleInputPayload はタクシー乗車中は丸ごと破棄（スロットル/ブレーキ/ステア＋ドア/ライト切替。入力がある場合のみ3秒スロットルのアクションバー警告「タクシー乗車中は操作できません。」）。DriveGoPayload はタクシーでは拒否しチャット通知。駐車アシスト（ACTION_PARK_ASSIST）もタクシーでは開始しない。
  - `command/UtCommands.java`: `/ut drive go`・`/ut drive point` にタクシー乗車中ガードを追加。`/ut taxi` のヘルプ文を新フローに更新。
  - `client/screen/VehicleControlScreen.java`: タクシー乗車中は全ボタン（運転系＋ドア＋ライト）を無効化し、「タクシー乗車中は操作できません。行き先はスマホで指定してください。」を表示（自動運転中の無効化より優先）。
  - 降車（Vキー/スニーク/`/ut leave`）と自動運転停止（X長押し）は塞いでいない（X停止は経路コード無変更）。
- 連携配慮: クライアント入口ファイルの編集は最後に実施し、直前に最新内容を再読して最小編集。Eチーム（簡単運転担当）の編集と競合なし。lang は ja/en 両方に taxi_start を追加。

### 検証（隔離ディスプレイ :107、自前コピーワールド run-taxi2=RouteTest複製）
- 配車→到着（約12秒）→`/ut board` で鍵なし乗車（taxi2-06〜08）。
- 操作画面ロック: G画面で全ボタン無効＋「タクシー乗車中は操作できません。行き先はスマホで指定してください。」表示。無効ボタンのクリックでもスロットル0.00・ドア閉のまま（taxi2-09/10）。
- サーバー側入力拒否: Wを3秒長押ししてもタクシー位置 (2.8, 68.0, 59.5)・速度0.0・バッテリー89% のまま不変（taxi2-11/12）。
- 行き先未指定でH長押し: 長押しヒント表示の後、チャット「行き先が指定されていません。先にスマホで行き先を選んでください。」で発進せず（taxi2-13）。
- スマホで行き先指定: タクシータブに駅3件・構造物（村）等が3ページ表示され、「駅: Central Station (1, 112, 1)」を選択→「行き先を設定しました」＋選択中表示（金色・ボタン無効化）（taxi2-14/15）。
- H 0.5秒長押しで発進→障害物迂回1回→22秒で「到着しました: 駅: Central Station (1, 112, 1)（付近）」（taxi2-16/17）。到着後は行き先が未選択に戻り、一覧が現在地基準で再計算されることを確認（taxi2-18）。Vキーで降車しセッション終了メッセージを確認（taxi2-19）。
- 追加の走行開始を3回実施（Airport/Harbor/村）: いずれも計画・フォールバック・発進・走行終了（到着/到達不可終了）のセッション側処理は正常。ただしこのワールドの中心部では経路途中の再フォールバックが近距離化しやすく、走行が短時間で終わることが多かった（既存の自動運転側の地形挙動）。
- X長押しの自動運転停止: コード経路は無変更でタクシーにも効く実装（クライアント送信・サーバー受信ともタクシー例外なし）。実地では4回試行したが、いずれも走行が先に到着/到達不可で終了し、走行中の停止メッセージとしては未実証（未了として正直に記録）。
- 専用サーバー回帰: 単独実行で合格（boot OK、11 definitions loaded、ut list/spawn 実行、rc=0、正常停止）。server-test/mods には本ビルドを配置済み。
- 変更ファイルのエンティティ監査: 0件（spawnEntity/EntityType等の実コード一致なし。UltimateTransportationClient の PlayerEntity import は既存のプレイヤー型参照のみ）。
- 検証用JAR（参考値、最終確定は統合側）: 343,388 bytes / 98 classes / MD5 df27f1fc7f2b12b665007e116bc01f70 / SHA-256 5eefb62633133b8cf7d37d2a0211655d07bc97c3ff6f5fd76caec222fa56fb1a（自前ワーク ~/.utbuild-taxi2 で単独ビルド、TaxiDestEntry.class と taxi_start lang の収録を内容確認済み）。
  - 注意: 簡単運転担当の FINAL-SUMMARY 記録には「337,350 bytes / MD5 df27f1fc...」とあるが、サイズの異なる2ファイルが同一MD5になることは通常あり得ないため、統合時はハッシュでなく内容（クラス一覧）で照合されたい。

## 2026-11-21 セッション2事後修正 fix3（自動運転フォールバック誤発動）検証記録
担当ファイルは road/RoadDriveManager.java のみ（公開API不変、phone/ と VehicleManager.java は未変更）。検証は display :101、自前コピーワールド Route2Test（run-fix3）で実施。時刻はJST。

### 再現（修正前＝セッション2統合JAR 343,388 bytes / MD5 e2dc20c59310cd857b8fb0565a0a8002）
平坦な台地（y=151）に高さ1.5mのオークフェンスを x=1976 に南北に張り、3マス幅の門（z 2012..2014）だけ開けた。西側 (1967.5, 2003.5) から東の (2100, 2000) へ `/ut drive point`:
- 計画ログ: reachable=false、理由「経路の途中に登れない段差・壁があります」→ 直後に route fallback（standIn の distToDest=3.0）が発動し、チャットに「目的地には到達できないため、近くの地点まで行きます…（元の目的地から約3 mの地点まで）」と表示された。ユーザー報告と同一の症状。
- 走行は 9.6m で終了（再計画1回、理由「経路の途中に他の車両がいます」＝自車の食い込み位置に置いた自前の禁止ディスク）。同じコマンドを食い込み位置から再送すると reachable=true len=129.3 で到着した＝目的地は当初から到達可能だった。
- 囲い（丸石壁2段、内部 (2130,2000)）への指定でも計画は到達不能→フォールバック（distToDest=6.0）までは設計どおりだったが、走行は柵際 9.7m で死亡した。

### 原因（コード＋ログ＋物理で特定）
1. 地形A*と厳格チェッカーの不一致：地形グリッドは2mセル中心間で最大2.4mの上昇を許すため、1.5mのフェンスを安い斜面として扱い「フェンス越え」の候補だけを出し、厳格チェッカー（上限1.15m）がそれを落とす。門を通る経路は探索されなかった。単一点迂回候補も障害物線の上に中間点を置くため、接近区間が柵の端セルを掠めて落ちた。
2. 走行軌跡：門経由の経路は中心線では合法でも、純追跡のコーナーカットで車体前方サンプルが門脇の柵セルを掠め、柵際で食い込んだ。
3. 再計画の自己中毒：食い込み位置の前方に置く禁止ディスク（r=3.5）が門と全出口を覆い、再計画も差し替えも失敗。ディスク起因の失敗が「他の車両がいます」と誤表示されていた。
4. 最終手段フォールバックに妥当性ガードがなく、開始直後の失敗では「失敗地点の3m手前」が開始位置のすぐ近くになり、数ブロックだけ走る無意味な走行が発生しうる構造だった。

### 修正（RoadDriveManager.java のみ）
- F1: 地形A*の各ステップで中間点列をサンプルし、半区間の上昇が1.15m超（または中間点が水）のステップを禁止。フェンス・壁がグリッド上の障害物になり、門が探索される。なだらかな斜面は従来どおり通る。
- F2: 迂回候補に2点方式（障害物の手前で横に避け、障害物線をオフセット位置で横切ってから目的地へ）を追加（オフセット ±5/±9m）。従来の単一点方式も残置。
- F3: 経路チェッカーは、始点が禁止ディスク内にある場合、そのディスクを出るまでのサンプルを免除（ディスクは実車体OBBに+0.7mの余裕を持つため、内側から出る走行は物理的に可能）。
- F5: 再計画の禁止ディスク半径 3.5m → 2.0m。
- F4: フォールバック受け入れガード acceptableFallback：開始位置から10m未満の代替地点は却下／目的地から40m超は却下／開始位置から見て目的地より遠く目的地から12m超離れる代替地点は却下。最終手段（失敗地点の3m手前）にも適用し、却下時は元の理由で発進を拒否する。
- C: 純追跡の見越し点を40°超の急カーブ頂点で止める（角切りで門脇セルを掠める問題への対策。通常の直線・緩カーブは不変）。
- D: 再計画が失敗した場合、直前に置いた禁止ディスクを除いて1回だけ再試行する（ディスクが唯一の開口部を塞いだ場合の復帰路）。

### 修正後の検証（ビルド MD5 6c8135e5… で実地、最終ビルドは javadoc のみ差分）
- テストA（再現ケース）: 計画 reachable=true len=143.4（門経由）、フォールバック表示なし、再計画0回で目的地 (2100.9, 151.0, 2001.0) に到着（fix3-14）。修正前は誤フォールバック＋9.6mで死亡。
- テストB（囲い）: 計画は到達不能のまま（正しい判定を維持）、フォールバックは目的地から3mの地点（囲いの入口前）で発動し、車は門を抜けて 178.5m 走行し代替地点に到着（再計画2回・差し替え1回経由）。修正前は 9.7m で死亡。※差し替え時の宛先ラベルが「（付近）（付近）」と二重になる表示上の既存癖を確認（セッション2由来、本修正の対象外）。
- テストC（池）: 池中心 (2075,2050) は水で到達不能のまま、岸の代替地点（目的地から24m）へフォールバックし到着。セッション2で検証済みの正しいフォールバックを維持。※初回試行は検証ハーネスのスポーン再送で同一座標に2台が重なり、車両同士のOBB衝突で動けなくなった（製品の不具合ではない）。重複車両を除去して再実行し合格。
- テストD（ガード拒否）: 車を門のない小さな輪（丸石壁2段）で囲み、遠方 (1980,2000) を指定 → 最終手段の代替地点がガードで却下され（ログ「route fallback: last-resort stand-in rejected by the guard」）、「自動運転を開始できません…（経路の途中に登れない段差・壁があります）」と理由付きで拒否。数ブロックだけの走行は発生しなかった。
- 食い込み姿勢からの復帰（参考）: 修正前は再計画が常に失敗した姿勢でも、修正後は再計画が成功するようになった（Dのリトライ発動もログで確認）。ただし鼻先が柵セル内に入り車体が浮いた極端な姿勢では、前進のみの自動運転では完全復帰できない場合が残る（手動の後退が必要）。
- 専用サーバー回帰: 単独実行で合格（boot OK、11 definitions loaded、ut list/spawn 実行、rc=0、正常停止）。server-test/mods には本ビルドを配置済み。
- 変更ファイルのエンティティ監査: 新規のエンティティ参照 0 件（ファイル内の "entity" 一致は既存公開APIの ServerPlayerEntity 型参照3件のみで、本修正の変更箇所には含まれない）。
- 検証JAR（参考値、最終確定は統合側）: 348,994 bytes / 98 classes / MD5 11f19c87a5152805335874b373bf1743（自前ワーク ~/.utbuild-fix3 で単独ビルド）。ビルドの過程で java/build/libs のJARも本ビルドに上書きされている（統合側で再ビルドされる前提）。

---

# セッション2事後修正（タクシー修正担当）: クリック乗車・自動帰還・行き先拡張（2026-11-21）

検証は隔離ディスプレイ :109 と自前コピーワールド（run-taxi3、RouteTest）で実施。検証JAR（参考値）: 349,071 bytes / 98 classes / MD5 06ad7e9bcf654e773953bfdf2b2205ef（自前ワーク ~/.utbuild-taxi3 で単独ビルド。fix3担当の RoadDriveManager 修正を含むツリーでビルド）。スクリーンショットは screenshots/ の taxi3-*（全69枚）。

## 不具合1: タクシーにクリックで乗れない — 再現と原因
- 修正前JARで再現: 配車到着後のタクシー正面から右クリックし、(A)素手=何も起きない、(B)スマホ所持=スマホ画面が開くだけ、(C)土所持=乗車成功、の3分岐を確認（taxi3-04〜06）。`/ut board` は成功。
- 根本原因は2つの複合: (1) 右クリック乗車が UseItemCallback のみに依存し、素手では vanilla の doItemUse が interactItem を呼ばないためコールバック自体が発火しない。(2) スマホ所持時は、先に登録された PhoneClient の UseItemCallback が SUCCESS を返してクリックを消費する（タクシーを呼んだ直後の自然な流れで必ず踏む）。レイキャスト形状・サーバー経路・施錠ゲートは無実。
- 修正（UltimateTransportationClient）: 対象車両の決定を boardTargetByClick に共通化し、ClientTickEvents.START_CLIENT_TICK で「画面が開いていない＋車両が照準内」のときだけ useKey の押下を先取りして同じ ACTION_BOARD を送る経路を追加。車両を狙っていないクリックには一切触れない。
- 修正後の検証: ケースA（素手）・B（スマホ所持、電話は開かない）・C（土）すべて「乗車しました（座席 0）」（taxi3-29/32、16:15〜16:17）。実利用フロー（配車→到着→スマホを持ったままクリック）でも乗車成功（16:45 の再乗車含む）。
- 施錠ゲート不変の確認: 施錠済み city_car に対し、キーなしクリック・未登録クリエイティブキー所持での `/ut board` はいずれも「施錠されています。対応する車両キーが必要です。」で拒否。正規キーを `/ut key` で発行した後は同じクリックで乗車成功（16:25）。ゲートは board() 集約のままで弱めていない。
- 留保: 施錠車へのクリック単体では、拒否がアクションバー表示のためスクリーンショットに残せなかった（同一 board() を通る /ut board のチャット拒否と、正規キー有無だけを変えたクリック対照実験で担保）。

## 不具合2: 降車後にタクシーが帰らない — 修正と検証
- 修正前JARで再現: 完走後・途中いずれの降車でも「タクシーはこの場所で待機しています。」でその場に残留（15:24/15:31）。コード上も帰還処理が存在しないことを確認。
- 修正（TaxiService）: セッションに RETURNING フェーズと帰還先フォールバック（配車時の位置 homePos）を追加。降車検知・待ち時間タイムアウトの両方から beginReturn に合流し、車両が完全停止してから RemoteDriveManager で帰還開始。帰還先は到達可能な最寄りの駐車ブロック（近い順に最大3件を試行）→ homePos → その場で解放。帰還完了でセッションを閉じ再配車可能に。帰還中に呼び出し人が再乗車したら乗車セッションへ復帰。帰還の制限時間5分超過時はその場で解放。完了メッセージは帰還先に応じて「駐車ブロックに帰りました／元の待機地点に帰りました」を出し分け（当初は常時「駐車ブロック」と出る不整合があり、検証中に発見して修正）。
- 検証で確認した帰還: (a) 待ち時間タイムアウト→帰還開始（新文言）→充電スポット (2.5, 68.0, 46.5) に駐車し充電100%（16:32、taxi3-49〜51）。(b) 座標ライド完走後の降車→帰還（16:40）。(c) 駐車ブロックライド完走後の降車→帰還（16:45）。(d) 走行中の途中降車→「運転席を離れました」で走行取消→即帰還開始→完了（16:48）。(e) 最終ビルドで座標ライド→降車→充電スポット (2.3, 68.0, 46.3) に正確に駐車（17:00、taxi3-69）。帰還後の再配車は (b)〜(d) の各サイクルで実施し成功。
- 留保: 共有プランナー（RoadDriveManager、fix3担当）のフォールバックが働く局面では帰還走行も短距離で完了扱いになり、タクシーが駐車ブロックまで届かないことがあった（機構としては開始→完了→解放まで正常）。また、充電スポット上に駐車したタクシーへの迎車が「障害物を避ける迂回路がなく到達できません」で2回失敗した（駐車ブロック上を開始点とする計画の問題。タクシー側の状態は正常に「待機中」へ戻っている）。いずれもプランナー側の事象として親へ報告。

## 拡張: 行き先（座標・駐車ブロック・充電スポット）
- 実装: TaxiService.computeTaxiDestinations が共有の目的地計算を後処理する。(1) 充電範囲内（駐車ブロックから水平±2・垂直±1、充電ルールと同一）に充電器がある駐車ブロックを「充電スポット (x, y, z)」にリラベル。(2) 半径160m・地表基準の補完走査で、共有走査（半径96m・高さ±10）から漏れる駐車ブロックを追加。(3) 駐車系を距離順に先頭へ。座標指定は TaxiService.setCoordinateDestination＋PhoneService の taxi_coord アクション＋タクシータブ下段の X/Z 入力欄（PhoneScreen、パネル高216→240）。到達可能性は従来どおり発進時に共有プランナーが判定。
- 検証: 一覧に「駐車ブロック (8, 67, 46)」と「充電スポット (2, 67, 46)」が距離順で表示（taxi3-46/55/60）。座標 (20, 70) を入力→「行き先を設定しました: 座標 (20, 70)」→H長押し発進→走行→到着（16:40、最終ビルドでも再確認 16:59）。空欄で設定→「座標は整数で入力してください…」のエラー文言（17:00前）。到達不能な行き先（Central Station／Harbor Station）は「到達不能です（経路の途中に水があり進めません）」と理由付きで発進しないことを2件確認（16:44/16:48）。既存フロー（行き先確定→H長押し→乗車中ロック）は不変。
- 留保: 補完走査が実際に必要になるケース（96m超・高さ範囲外の駐車ブロック）の実地検証は未実施（フィクスチャの駐車ブロックは共有走査の範囲内だったため、補完走査は未発動のまま。コードレビューとコンパイルで担保）。座標の到達不能ケースは駅行き先で代替確認した（座標そのものの到達不能は未実施）。

## 回帰・監査
- 専用サーバー回帰（run-server-test.py、最終JARを server-test/mods に配置して単独実行）: boot OK（102s）、11 definitions loaded、ut list/spawn 実行、rc=0、正常停止。
- 変更ファイルのエンティティ監査: パターン1（生成・登録）0件。パターン3の一致は ServerPlayerEntity・getEntityPos・説明コメントのみ（生ログを reports/ENTITY-AUDIT-raw.txt に追記）。
- 変更ファイル: phone/TaxiService.java、phone/PhoneService.java、client/phone/PhoneScreen.java、client/phone/PhoneClient.java（コメントのみ＋座標下書きの static 追加）、client/UltimateTransportationClient.java。road/RoadDriveManager.java は未編集（公開APIのみ使用）。VehicleManager.java は変更不要だった。

## 改善セッション3 Team P（ブロック/コマンド）検証（2026-11-21）
- ビルド: 共有ツリーは他チームのセッション3 WIP でコンパイル不可（Rinku/Gfx/RtBridge 等、Team P ファイルのエラーは 0 件）のため、隔離コピー ~/ut-mgmt3-project（他チーム未完部のみコピー内でスタブ化、共有ツリーには入れていない）で検証。javac OK 126 classes。検証 JAR（参考値）: 433,810 bytes / MD5 4437af060992dac4cf18fd57c3d2dca5。
- 専用サーバー回帰（最終ビルド）: boot OK、11 definitions loaded、ut list/spawn 実行、rc=0、正常停止。
- 合体ブロック充電（クライアント実地、run-mgmt3 / Route2Test）: 石プラットフォーム上に駐車ブロックのみ（周囲に充電ブロックなし）を設置し、city_car をバッテリー20%で自動運転駐車（ブロック中心に停止）→ /ut list 実測で 100% まで上昇。合体前はこの構成では充電不可能だった。スクリーンショット screenshots/mgmt3-07-charging.png。
- 削除コマンド（クライアント実地）: 乗車中に /ut remove <uuid接頭辞> → 「削除できません … 乗員がいます（1名）」と対象表示つきで拒否。降車後に同じコマンドで「削除しました」。type 一括のプレビュー表示（対象一覧＋30秒以内の confirm 案内）と、期限切れ confirm の拒否メッセージも実地確認。
- 永続化（バイトレベル確認）: 削除後の自動セーブ（03:00 の ultimate_transportation_vehicles.dat）に削除車両の UUID が存在せず、対照の車両（maglev 3台・フェリー）は存在することを確認。
- コンソール検証（専用サーバーに同ワールドの35台データを投入）: /ut admin status（総数35・カテゴリ別 air2/rail10/road22/water1・車種別集計・施錠19・バッテリー平均90% を表示）、admin list water、admin info が動作。編成所属車の単体削除は「編成（2両）に属しています。編成ごと削除は /ut remove consist …」と理由つき拒否。/ut remove type maglev_shinkansen → confirm で「3 台を削除しました」。/ut remove consist で2両一括削除。最終 list は30台、停止後の保存データでも削除済み5台が不在・フェリーが残存。
- エンティティ監査: 変更・新規ファイル（UtBlocks / UtCommands / UtAdmin / VehicleManager の chargerNear ハンク / TaxiService の chargerNearParking ハンク）に生成パターン 0 件。
- 未検証・留保: (1) 共有ツリー全体の統合ビルドは他チーム WIP のため未完（統合側で要再ビルド）。(2) GUI クライアントが環境のリソース競合で2回強制終了されたため、/ut admin tp と /ut remove near の GUI 実地は未実施（near は同一の UtAdmin 経路、tp は requestTeleport 1行。confirm の実行成功はコンソールで実証済み）。(3) 駐車アシストの B キーは低速レンダリング環境で入力が届かず、充電検証の駐車は /ut drive go（駐車ブロック行き）で代替した。アシスト完了表示の「充電スポット」判定は UtBlocks.isChargingSpot に一元化済みで、コード上は合体ルールに追随する。

## 2026-11-21 改善セッション3・Team N（Web UI/カーナビ/スマホ）検証記録
- 依存解決: Rinku 3.0.4-1.21.11-fabric（Modrinth、821,693 bytes）を java/libs/ に取得。manual-build.sh にステップ3bを追加し、fabric-api と同様に intermediary→named リマップ（rinku-named.jar 832,806 bytes）してコンパイルクラスパスにのみ追加。製品 JAR への同梱なし（jar tf で de/keksuccino・org/cef が 0 件であることを確認）。
- コンパイル: 実ツリー全量ビルド成功（javac OK: 168 classes）。自分のファイル（webui/ 全12ファイル、NaviScreen、PhoneClient、PhoneService、NaviService、NaviDataPayload/AdminDataPayload/NaviRequestPayload、共有編集3ファイル）はエラー 0 件。NaviDataPayload は PacketCodec.tuple の上限（16項目）超過を手書き PacketCodec.of に変更して解消。
- 専用サーバー回帰（run-server-test.py、自分の最終 JAR を server-test/mods に配置して単独実行）: boot OK、11 definitions loaded、ut list/spawn 実行、rc=0、done=True、正常停止。※1回目は他チームのサーバーが 25565 を使用中で bind 失敗（コード無関係）→ ポート解放後に再実行して合格。
- クライアント起動確認（Rinku 無し＝フォールバック環境、client-test/run-web3、display :119）: タイトル画面到達を確認（screenshots/web3-client-title.png）。検証用 JAR は実ツリー＋自修正そのまま、コピー側のみ (a) Team U の Ore ミックスイン19件を未登録化（refmap 未整備で実ツリー現状はミックスイン適用クラッシュするため）、(b) KeyBinding.Category.create() の重複2箇所を値インスタンス化（後述バグ参照）。
- 自分のバグを発見・修正: WebUiClient が KeyBinding.Category.create() を二重登録しクライアント起動クラッシュ（crash-2026-11-21_03.15.08）。Category は record のため、同 id の値インスタンスで代替して修正（登録順非依存）。
- 統合ブロッカー（他チーム分、親へ報告）: (1) render/GfxSettings.java:98 と UltimateTransportationClient.java:109 が同じカテゴリを create() し、実ツリーのクライアントがエントリポイントで必ずクラッシュする。(2) Team U の Ore ミックスイン19件は ultimate_transportation.refmap.json に対応エントリがなく、ミックスイン適用でクラッシュする（OreBackgroundMixin の renderBackground、OreScreenSwapMixin の setScreen 等）。
- エンティティ監査: 自分の新規・変更ファイルに生成系パターン 0 件（一致はスマホの「呼ぶ」=summon アクション名のみで無関係）。
- 未検証: CEF 実描画、Web ページの実機表示・操作、ブラウザアプリの実動作、ワールド内でのフォールバック画面表示（スマホ/ナビを開く操作）。この環境がヘッドレスであるための当初範囲どおり。
- 検証 JAR（参考値）: 実ツリービルド 6,147,768 bytes / 168 classes / MD5 45d9d92870809baac80313833e33725b（build/libs は他チームの後続ビルドで上書きされたため、私蔵コピーを ~/.web3-final.jar に保持。server-test/mods にはこの JAR が配置済み）。最終確定は統合側。

## セッション3 Team U 追記（統合ブロッカー対応: refmap / タイトル到達検証）

- refmap 監査（メンバー単位）: `ultimate_transportation.refmap.json` には Ore ミックスイン18クラス全件・メソッド20エントリが `mappings` と `data.named:intermediary` の両セクションに一致して存在することを確認。全 @Inject/@Invoker ターゲット文字列との照合でも欠落なし（唯一フラグが付いた OrePanel はミックスインではなくヘルパークラスで mixins.json 未登録）。最終 JAR 内蔵 refmap でも同一内容を再確認。
- 自分の検証で発見・修正した実バグ: `OreHudMixin` の @Invoker メソッドが非 abstract（throw ボディ付き具象メソッド）で、InGameHud 変換時に InvalidAccessorException → クライアントクラッシュ（crash-2026-11-21_04.29.48）。クラスとメソッドを abstract 化して修正（private abstract は javac 不可のため修飾子なし abstract）。
- 起動クラッシュのもう1件の切り分け: KeyBinding.Category 二重登録（crash-2026-11-21_04.21.24）は、私のビルド#3 JAR が Team G の GfxSettings 修正前（create() 版）をコンパイルしていたための陳腐化が原因。現行ソースの GfxSettings はコンストラクタ版（登録なし）で、create() は UltimateTransportationClient の1箇所のみ。バイトコードでも確認済み（Category は record、コンストラクタは CATEGORIES に登録しない）。
- タイトル到達検証（自分のクライアント run-ore3 / display:115 で実測）: 修正後ビルドで起動し、タイトル画面に到達・表示を確認（screenshots/ore3-refmap-title-ok.png）。起動ログ全体で Mixin apply failed / Critical injection / was not located / could not find any targets / InjectionError / InvalidAccessor のいずれも 0 件。新規クラッシュレポートなし。UT 初期化ログ・LWJGL バックエンド起動も確認。
- 検証 JAR（参考値）: 6,150,238 bytes / 168 classes / MD5 c969bc717f58ccab0391b89d51aeca2d（build-ore3-5、私の UT_BUILD_WORK=$HOME/.utbuild-ore3 ビルド）。

## 2026-11-21 改善セッション3 Team A（自動運転）検証記録

対象: road/RoadDriveManager.java のみ変更。検証は隔離コピー ~/ut-auto3-project（統合済みベースライン＋自変更のみ、display :113、run-fix3 のコピーワールド Route2Test）で実施。検証 JAR（参考値）404,352 bytes / 99 classes / MD5 232910c91c5050f648b686ecfad7530f。専用サーバー回帰は最終 JAR で合格（Done・11 定義・rc=0・クリーン停止）。

- 項目1（再計算の粘り）: 再計算上限 2→24、再計算ごとに探索ボックスを +25（最大 +200）拡大、開始時も失敗時は +50 刻みで最大 +200 まで段階拡大（ログ `[UT] route plan escalated`）。スタック時は 再計算→後退マニューバ（最大6回、真後ろへ最大4m/3秒）→フォールバック→終了 の段階エスカレーション。15m 以上前進した後のスタックは別インシデントとしてカウンタをリセット。実測: フェンス門での接触→再計算1回で到着（dist=212.0）。囲い内からは全幅失敗→フォールバックもガードで拒否→理由つき拒否「自動運転を開始できません: …（経路の途中に登れない段差・壁があります）」を表示し車両は動かなかった。
- 項目2（最初から障害物を踏まない）: fix3 の F1/F2 を全面化。道路候補は失敗セルを禁止して1回だけ再探索、地形は落下着地セル（terrFall）を通過可能化し水・地面なしセルを全候補で除外、迂回は第一失敗点＋地形失敗点の二点基準に拡大、横方向中継候補（±最大40m）・駐車アプローチ候補（周囲8点＋中心）・脱出候補（行き詰まり時の8方位第一レグ）を追加。全候補が checkRoute の厳密検証（中心線＋車両キープアウト円盤）を通った場合のみ採用。実測: 目的地ちょうどに他車両が駐車している場合は全幅で「経路の途中に他の車両がいます」と正しく失敗し、3m 先の代替地点へフォールバック到着した（円盤判定が計画段階で効いている証跡）。
- 項目3（未ロード区間）: 進路コリドー（直線±1チャンク帯、最大256チャンク）を専用チケット（非永続・FOR_LOADING|FOR_SIMULATION、レベル31）で保持し、計画前に同期ロード。到着/停止/失敗/拒否で必ず解放し、tick のスイープが孤児保持を120秒で回収。実測: 東方向への長距離指定で「経路周辺のチャンクを読み込んでいます…（約38 チャンク）」を表示、`[UT] chunk load: corridor=101 newlyLoaded=1 ms=12289`、地形理由で拒否された際も `[UT] chunk release: chunks=101` と全解放を確認。通常走行でも到着ごとに release（12/35/38/40 チャンク等）を複数回確認。
- 項目4a（駐車ブロック上の開始セル）: 駐車（充電）ブロック上にスポーンした車両から複数回計画し、いずれも同一 startDrive 内で計画が成功して発進・走行できた（フォールバック経由含む）。開始セルの問題は有人経路では再現せず。なお当初の「失敗」に見えたケースは目的地ちょうどに別車両が駐車していたための正しい失敗だった。
- 項目4b（フォールバック手前完了）: 駐車目的地については代替地点の許容距離を 40m→12m に制限（充電スポット至近の代替を防ぐ）。座標目的地では従来どおり最大40m。実測では代替地点 3m/6m/24m への到着を確認。
- 後退マニューバの実地発動は未了: 本日の全スタックは再計算（第1段階）で解消したため、後退が発動する条件（再計算失敗時）に至らなかった。コード上の発動条件・上限・後方ブロック検知は実装済み。
- 環境制約: 他チームと共有の VM が逼迫し、検証クライアントが2回フリーズ/強制終了した（Team P の記録にも同様の事象あり）。タクシー経路（RemoteDriveManager）からの駐車スポット発進の実地は未了（同ファイルの MAX_REPLANS=2 と再計算時の除外なし呼び出しは phone チーム側ファイルのため未変更。計画自体は planPreviews 経由で本変更の恩恵を受ける）。
- スレッドセーフ: 計画系 API（planRoute/planPreviews/Planner）は再入可能に実装（計画中の共有状態書き込みなし、保持マップは ConcurrentHashMap 化、チケット操作はサーバースレッド限定＋ticketLock）。詳細は最終報告参照。

## セッション3 Team V（車両物理/操作）検証記録
検証は隔離コピー ~/ut-veh3-project（display :120、コピーワールド run-veh3）で実施。最終検証ビルド build 11（参考値）6,150,578 bytes / 168 classes / MD5 df5ce9c5b2ea1f144e677f12dff8c357。専用サーバー回帰合格（Done 5.468s、11定義、ut list/spawn 実行、正常停止 rc=0）。スクリーンショットは screenshots/veh3-*。
- ドアフロー（項目5）: タクシーで「クリック1=開扉+案内→クリック2=クリック位置の席（後方クリックで座席1）→車内側面クリック=閉扉」を実測（veh3-17/18/19）。city_car（施錠車・鍵所持）でも開扉→前方クリックで座席1/北側前方で座席0（運転席）→運転席から閉扉を実測。鍵なしで施錠車をクリックすると「施錠されています」で開かない（veh3-25）。タクシーの鍵なし乗車例外は維持。/ut board 等の従来手段も併存。
- 全座席着席（項目4）: city_car の座席0/1/3、タクシーの座席1 へのクリック着席を実測。残りの座席も同じ chooseSeat 経路。
- 起立/歩行（項目3）: タクシー（前方内壁でクランプ、veh3-20/21/22）、city_car（veh3-29）、freight_truck（貨物室内を歩行し内壁付近で停止、veh3-103/104/106）、small_plane（胴体内、幅は翼幅でなく胴体幅2.2にクランプ、veh3-108）、ferry（船体フットプリント内で歩行、veh3-143）で実測。バス・列車はセッション1で実証済みの仕組みを全車種へ拡張（clampToInterior の一元化）。注: 0-1fps の極端なラグ環境では描画が一時的に壁を越えて見えるが、サーバー側では内側へ引き戻されることを確認（veh3-105/106）。
- 衝突・道路（項目1）: 正面衝突は壁面−半長で正確に停止（中心 x=57.8 = 壁60−2.2、veh3-33）。斜め接近（-150°）では壁接触後に x が頭打ちのまま北へスライドする軌跡を実測（Δz 実測 -14.4 に対し直進予測 -7.1、veh3-94/96/97）。車両同士は駐車車両の角への接近で接触停止（veh3-86/88 ほか）。
- 衝突・水上: フェリーが 151m 航行して対岸に座礁停止（(48.5,60.2,304.0)、全開でも 0.1m のみ前進・速度0、veh3-146/147）。
- 衝突・航空: build 8 で 1ブロック壁の高速貫通（サンプル行間トンネリング）を再現し、build 9 で掃引（サブステップ≤0.9m）チェックを追加。build 11 では翼幅ボックス内の実障害物（駐機場の木々、壁への翼端接触）で地上走行が阻まれることを確認したが、開けた場所での壁へのフラッシュ停止の計測は未達成（未検証として明記）。
- 衝突・鉄道: 手動 commuter が停車中の新幹線の手前で停止し全開でも前進しないことを確認（veh3-127。ただし InfraManager の競合停止との切り分けは完全ではない）。ブロック障害物への停止は未検証: プラットフォーム上の手動列車が東進不能な事象を切り分けし、重なりスポーン・自作壁への鼻サンプル接触・高架路線との2D誤判定（build 11 で垂直ゲート追加により修正）を除去したが、なお解消せず。Uキー診断では埋没・重なりなし。残る候補は前方地形プローブと地形の相互作用で、統合フェーズで再調査が必要。
- 埋没/重なり復旧（項目2）: 再現条件を特定（/fill で車両を完全に埋める、同一地点への二重スポーン、壁への斜め接触）。制御実験: 石（y67..70）で完全に埋めた city_car 2台が約6秒後に上面（y=71.0）へ押し出され復旧（veh3-102）。同一スポーンの2台は約25秒後に 2.1m 側方へ自動分離（veh3-101）。手動復旧は U キー（乗車中に対象車両へ作用、結果をメッセージ表示）。
- 検証中に発見し修正した不具合: (a) 斜め薄壁で前方プローブのサンプル間隔をすり抜け最大約0.8m めり込む → ボディ上部帯の重なりチェック追加（build 8）。(b) 高速時のサンプル行間トンネリング → 空/水/道路に掃引チェック（build 9）。(c) 壁に停止した飛行機を埋没復旧が誤って押し出す（翼端接触の誤検出）→ 埋没検出のサンプルを車体中心部に限定（build 10）。(d) 車両同士の判定が 2D のみで高架路線と地上車両が誤衝突 → 全カテゴリに垂直重なりゲート（build 11、分離判定にも適用）。

## セッション3 統合検証（2026-11-21、統合担当）

- 統合ビルド: manual-build.sh（単独実行）で javac OK / 168 classes。確定JAR 6,149,662 bytes / MD5 11c5f3fe477385961606642db6422402（OreUI修正後の再ビルド値。修正前は 6,149,699 bytes / d8dfe3692ef4c25da3b3e48e1df33a8c）。
- 専用サーバー回帰: 修正前・修正後の両JARで合格（boot OK、ut list / ut spawn commuter_train、stop で rc=0）。
- エンティティ監査（31回目）: java/src 全体を grep（spawnEntity / EntityType. / ArmorStand / Display系 / SummonCommand 等）→ 実コード一致 0 件。
- クライアント起動（OreUI オフ、統合JAR）: タイトル到達（integ-01-title.png）。Mixin apply failed / InvalidAccessor / Critical injection いずれも 0 件、crash-reports なし。残る ERROR はオフライン認証・サウンド・Realms 等の環境由来のみ。
- クライアント起動（OreUI オン、修正前JAR）: 読み込み画面で停止しタイトルへ進まないことを再現（integ-02 / integ-03 が同一フレーム、ログは atlas 生成で停止、jstack ではレンダースレッドは通常ループ内で待機、dev.ut のスタックなし）。原因は OreLoadingMixin の HEAD キャンセルが SplashOverlay.render 内の完了・フェード処理まで止めていたこと。
- クライアント起動（OreUI オン、修正後JAR）: OreUI タイトル画面に到達（integ-04-oreui-fixed.png、フラットボタン＋緑アクセント、Mixinエラー0件）。OreUI オフも再確認し通常タイトル到達（integ-05-oreui-off.png）。
- スマートフォン（フォールバック版）: 統合JARで既存ワールド（RouteTest）に参加し、/ut phone でアイテム付与→手持ち右クリックでスマホ画面が開くことを確認。タクシータブに実データ（待機中タクシー1台、行き先案内文、座標 X/Z 入力欄、「座標を行き先に設定」「タクシーを呼ぶ」等）が表示された（integ-06-phone.png / integ-07-phone-open.png）。Web 版（Rinku）の実描画はこの環境では未検証のまま。
- 上限撤廃のコード検証: RoadDriveManager の立ち往生処理（4秒停止→tryReplan、失敗時は後退→代替地点→理由付き終了の順）と RemoteDriveManager の同処理（4秒停止→replan、経路なしでのみ理由付き終了）を読み直し、上限撤廃後も終了条件が保たれることを確認。実地の走行再検証は Team A の検証済みコースと同一コード（上限条件のみ除去）のため統合では未実施。

- 鉄道の手動列車がプラットフォームで東進できない事象（Team V 残件）の統合時再調査: 再現には至らず未解決のまま known issue とするが、コード読みで候補を2点に絞った。applyRailCollision（VehicleManager.java:1408-1410）の (a) pathBlockedFrom が道路用の段差上限 ROAD_MAX_STEP を鉄道にも流用しており、前方の地形上昇（ホームや盛土）を壁と判定しうる（方向依存なので「東だけ進めない」と整合）。(b) countBoxPointsInBlocks の車体サンプル（高さ 0.3〜height-0.3、内側オフセット 0.15）が、車体フットプリント内に入るホームブロックを「埋没」と判定しうる。自動運転列車は同メソッドの対象外（InfraManager 管轄）のため影響なし。手動列車同士の車両衝突停止（firstVehicleHit）は Team V が検証済み。修正方針の候補: 鉄道では段差ルールを外し、車体サンプルの下限をホーム高さ（約1.3m）より上にする。ただし Team V の検証済み挙動を壊す恐れがあるため、再現ワールド（run-veh3）での確認なしに統合では変更しない。
- /utrt 実地確認（Team G 残件の一部）: 統合JARのクライアントで /utrt を実行し、ゲーム内チャットに検出レポートが表示されることを確認（integ-08-utrt.png）。この環境では vkCreateInstance が失敗（VkResult -9、Vulkanドライバ不在）し、「レイトレーシング対応の Vulkan デバイスがありません。通常描画で動作しています。」とフォールバック表示された。検出とフォールバックの動作は確認済み。RT描画そのものは RTX 実機でのみ検証可能（未検証）。

- Sodium 0.8.14（MC 1.21.11）同時導入確認（Team G 残件）: 統合JAR＋Fabric API＋Sodium を mods に入れた run-sodium で起動し、タイトル到達（integ-09-sodium-title.png、Mixinエラー0件、Sodium の回避策警告は llvmpipe 環境由来の NO_ERROR_CONTEXT_UNSUPPORTED のみ）。続けて RouteTest ワールドに参加し、Sodium の描画で UT のカスタム描画車両（city_bus）が正しく描画されることを確認（integ-10-sodium-world.png）。1.21.11 の Sodium 互換は「同時起動＋ワールド内描画」まで確認済み。
- Team G のモデル BEFORE/AFTER 対比（残件）: BEFORE 側のカメラ位置がファイル名・記録から特定できないため、同一視点の対比撮影は統合では再現しなかった。代わりに統合検証のスクリーンショット（integ-08 / integ-10）で強化後の city_bus モデルが実描画されていることを確認済みとして記録する。

## Ore UI 公式基盤（@react-facet）組み込み試験（2026-11-21 19:37 JST・統合者実施）

- 対象: Web UI のカーナビページ。従来の素のJS版 navi.html を残しつつ、新規 navi-facet.html + navi-facet.js を追加し、WebNaviScreen の参照を navi-facet.html に切替（1行変更＋javadoc更新）。
- 実装: React 18.3.1 + @react-facet/core 18.6.0 + @react-facet/dom-fiber 18.6.0（いずれも Mojang ore-ui 由来・MIT）。ソースは webui-facet/src/navi-facet.tsx、esbuild で本番バンドル 337,809 バイト。サーバpush全体を単一の WritableFacet に保持し、各表示要素は useFacetMap で派生 Facet を作り、useFacetEffect で DOM へ直接反映（React再描画なしで葉だけ更新）。ブリッジ規約（UT.onPageReady / UT.action）は従来と同一。
- 検証1（ヘッドレス）: jsdom で実ページ＋実ut.js＋実バンドルを読み込み、UT.onData で駆動する smoke-test.mjs が全16項目 PASS（初期表示、速度/旋回/残距離/ETA/状態の表示、目的地2件と到達不可の無効化、停止ボタン表示、2回目のpushでのFacet更新、出発ボタンの cefQuery 送信）。canvas は jsdom に実装がなく描画のみ未実行（コード側で null ガード済み、CEF では実在）。
- 検証2（ビルド/回帰）: 統合ビルド成功（168クラス）、専用サーバー回帰 PASS。最終JAR 6,211,338 バイト / MD5 fa69a29d488797c089e927460a9b0f76。JAR内に navi-facet.html / navi-facet.js / THIRD-PARTY-NOTICES.txt（MIT表記：Microsoft・Meta）を含むことを確認。
- 未検証: Rinku/CEF 実機での Facet 版ナビの実描画・操作（この環境に Rinku なし。従来どおり）。問題があれば WebNaviScreen の参照を navi.html に戻すだけで切り戻し可能。
- 位置づけの正直な注記: ore-ui リポジトリが公開しているのは @react-facet 等の基盤のみで、Bedrock 実画面の見た目そのものではない。本組み込みで得られるのは公式の状態管理基盤とその性能特性であり、OreUI の見た目の再現は従来の自作スキンのまま。

## 改善セッション4 統合・検証記録（2026-11-22 00:15 JST、統合者）

- 最終JAR: java/build/libs/ultimate-transportation-0.1.0.jar、12,722,374 バイト / 199 クラス / MD5 91ca041241361c069ef3dd0d17115910。JAR内容確認: JCEF系 nested jar 5本 + lwjgl-vulkan、FSR/FGシェーダ5本、navi-facet 資産、THIRD-PARTY-NOTICES（@react-facet/React/AMD FSR1/jcefmaven/JCEF/JOGL/Commons Compress）収録、fabric.mod.json に rinku 記載なし。
- 統合作業: (1) manual-build.sh の javac クラスパスに META-INF/jars/*.jar を追加（Team W申し送り）。(2) Team C のコンパイルエラー4件を統合者が修正: 1.21.11 で削除された Inventories.readNbt/writeNbt を ItemStack.CODEC + NbtOps 方式に置換（保存形式は "Items" リスト+Slot バイト）、Inventories.split→splitStack、remove→removeStack。(3) FSR/FG キーバインドの lang エントリ追加（ja/en）。(4) THIRD-PARTY-NOTICES に AMD FSR 1 と JCEF スタックの帰属を追記。(5) スマホ→チェスト連携を配線: PhoneService に "open_chest" 分岐、PhoneScreen 車両タブに「収納」ボタン（呼ぶ/施錠ボタンを 44→32px に詰めて配置）、phone.html に data-chest ボタン+バインド追加（WebPhoneScreen は default で転送）。
- **統合で発見・修正した重大バグ**: FSR の mixin 3本（FsrFramebuffer/FsrGameRenderer/FsrWorldRenderer）が本番JARで起動時クラッシュ（InvalidInjectionException: 'getFramebuffer' が見つからない）。原因は2段: (a) refmap に FSR 分のエントリが無かった、(b) アノテーションが単純名指定で、本コードベースの慣例（完全記述子指定）と異なり refmap キーと一致しなかった。対策: refmap に4ターゲット追加（yarn mappings から intermediary 名を機械解決）＋アノテーションを完全記述子に変更。再ビルド後にクライアント起動成功を確認。
- 検証済み（実クライアント、RouteTest ワールド）: タイトル到達、ワールド参加。/ut tpmode on のチャット応答。/utgfx 状態表示（FSR1/UTフレーム生成の項目あり）。拡張描画ON＋FSR Quality(67%) 同時有効で描画継続（s4-after-02）。UTフレーム生成 ON（パフォーマンス）で描画継続・クラッシュなし（s4-after-03）。スマホ通常UI: 6タブ（タクシー/車両管理/お知らせ/メッセージ/ブラウザ/管理）表示、ブラウザタブでテキストブラウザが example.com へ取得を試行し SSL エラーを日本語で正直表示（本VMの Java TLS 破損が原因、コード側のエラー処理は設計どおり動作）。車両乗車（ドア→座席3）。**Cキーで車両収納が開き、土ブロックの出し入れを確認**（s4-after-09/10）。フォトリアル BEFORE/AFTER: 同一カメラ（9.6,69.6,59.8, yaw144/pitch8、拡張ON、時刻6000）で旧JAR（fa69…）と新JARを比較撮影（s4-before-01 / s4-after-01・02）。新側でテール全面ライトバー等の追加造形を確認。
- 専用サーバー回帰: PASS（boot OK、ut list/spawn、正常停止）。エンティティ監査: 実コード 0 件。
- 未検証: CEF 実描画（本VMではエンジンクラス読込自体が失敗し通常UIフォールバックのみ確認。フォールバック動作は実証済み。実機初回確認はユーザーPC）、テキストブラウザの取得成功ケース（VMのTLS破損のため）、FSR/FG の実FPS・見た目、自動運転の実走行再検証（Team A の提案再現ケース含む）、移動スムージングの体感、テレポートモードの実発動、チェストの再起動後保持（保存コード経路はコンパイル＋出し入れまで確認）、ナビ画面の実機表示。

## 改善セッション5 統合検証（2026-11-22）

- 最終 JAR: 12,774,883 bytes / 216 classes / MD5 594dd9227340abd4fcf8efe46c83f879。専用サーバー回帰 合格。エンティティ監査 0。
- クライアント実機（run-s5, RouteTest）: タイトル/参加 OK。/utweb status の文言と JCEF 自動起動なしを確認。/utsettings 全項目表示（統合で発見した低丈レイアウト崩れをコンパクトレイアウトで修正し再検証）。スマホ7タブ、SNS 投稿といいねを実操作で確認。カーナビ受信後レイアウト正常（応答待ち表示と検索欄の重なりも統合で修正し再検証）。
- フォトリアル: 同一カメラ BEFORE（セッション4 JAR）/AFTER を撮影。プレート文字・ガラス反射筋・タイヤ模様・塗装質感の追加を確認、暗転なし。拡張 OFF 同一性は車両部一致（全画素差 0.89% は背景の雲・木葉のみ）。
- OreUI ON: タイトル（フッター非重なり）とポーズ（タイトル非隠れ）を撮影確認。
- Iris: 1.10.8 + Sodium 0.8.14 共存で起動・参加・設定画面「導入済み（パック未使用）」を確認。パック有効時のスタンドダウンはコード確認のみ。
- 未検証: Rinku/MCEF 実描画、SNS の他者ライブ反映と再起動後永続化、FSR/FG の実 FPS、Bedrock 実機、Horizon 実クライアント、26.3 への反映。
- 詳細: reports/session5-integration.md。スクリーンショット: screenshots/s5-*.png。
