# 改善項目7+8 検証報告（2026-12-15）— Web UI / RTX / FSR・FG / Bedrock / Horizon

検証のみ（ソース編集なし）。ユーザー承認済み（2026-12-15、実行リスク説明後）。
エンティティ完全不使用の前提は維持。**検証済みと未検証を分離し、数字は実測のみ**。捏造なし。

## 結論サマリ

| 項目 | 結果 | 実測数字 |
|---|---|---|
| (7) Web UI 実描画（Rinku/MCEF/CEF） | **未検証**（環境ブロッカー） | CEF起動不可（既記録 exit 28）、Rinku/MCEF は mods 未導入 |
| (7) RTX 実描画 | **未検証**（RTX GPUなし）。llvmpipe ソフトウェアRTの dispatch は実行できたが **ヒット0** で描画成立とは言えない | 640×400、covered **0/256,000 px**、1回目 2,072ms / 2回目 11ms（全ミス） |
| (7) FSR/FG 実FPS | **未検証**（GPUなし。llvmpipe の FPS は実機指標にならない） | 数字なし（測っていない） |
| (8) Bedrock ロジック | **検証済み** | logic-test **276/276 合格**（exit 0） |
| (8) Bedrock パッケージング | **検証済み**（静的） | .mcaddon 5エントリ、全件ソースとバイト一致、zip整合OK |
| (8) Bedrock 実機/Realms | **未検証**（実機なし） | — |
| (8) Horizon cargo test | **検証済み** | **120/120 合格**（ut-core 105 + adapter 10 + ut-render 5）、警告0 |
| (8) Horizon 実機 | **未検証**（本体なし＋マニフェストのコミットピンがプレースホルダ） | — |

## 環境（2026-12-15 実測）

- GPU: **なし**。`nvidia-smi` なし、`/dev/dri` なし、lspci に VGA/3D デバイスなし。
- Vulkan: Instance 1.3.275、デバイスは **llvmpipe (LLVM 20.1.2, 256 bits)、deviceType=CPU** のみ（Mesa 25.2.8）。`VK_KHR_ray_tracing_pipeline` / `acceleration_structure` / `ray_query` 拡張はソフトウェア実装として露出するが、これは RTX（RTコア）ではない。
- OpenGL: Mesa llvmpipe（ソフトウェア）。DISPLAY なし、Xvfb / xvfb-run / vulkaninfo は存在。glxinfo なし。
- Java: OpenJDK 21.0.13.1。Node: **なし**（`node: command not found`）。代替として bun 1.4.4（`/opt/hatch-image/bin/bun`）で Bedrock ロジックテストを実行した（`node:` 組み込み import 互換で完走）。**Node 実機での実行は未実施**である点は明記する。
- cargo/rustc: 1.75.0。Python 3.12.3。CPU 4コア、メモリ 7.8GiB（空き僅少）。

## (7) Web UI 実描画 — 未検証

確認した事実:

- バックエンド解決順は Rinku → MCEF → 内蔵JCEF（`/utweb builtin` 明示時のみ）→ バニラフォールバック（`reports/session5-webui.md`、コード `webui/WebUi.java` 等）。
- 現在の検証用クライアント `java/client-test/run/mods/` には fabric-api と UT JAR のみ。**Rinku JAR は `java/libs/rinku_fabric_3.0.4_MC_1.21.11.jar`（821,693 bytes）に存在するが mods 未導入**。MCEF JAR はリポジトリ内に存在しない（`McefWebBackend.java` のみ）。
- 内蔵CEFはこのVMで起動できないことが既に実証済み（`reports/session4-webui.md`: `ContentMainRun failed with exit code 28`、CefApp が INITIALIZATION_FAILED、Swing 標準埋め込みでも再現＝環境非互換）。今回、約150MBのCEFネイティブ再ダウンロード＋再試行は、既知ブロッカーの再現にしかならず、並行編集中の Java コード／JAR の陳腐化リスクもあるため実施しなかった。
- 静的検査のみ実施: `html/ut.js` と `html/navi-facet.js` は bun で構文OK。HTML資産は control/map/navi/navi-facet/phone の5ページ＋ut.css。
- **未検証**: Rinku/MCEF/内蔵CEF のいずれでも、実描画・入力・cefQuery ブリッジのライブ動作。フォールバック（通常UI）動作は過去セッションで確認済み（README記載）だが、今回の再確認はしていない。
- 実機確認手順（ユーザー機）: Rinku 3.0.4 を mods に入れ `/utweb status` → スマホ/ナビをWeb UIで開き描画・クリック・入力を確認。MCEF は対応フォーク導入時のみ。内蔵は Rinku/MCEF 無し環境で `/utweb builtin`。

## (7) RTX 実描画 — 未検証（llvmpipe 試行結果つき）

実施した試行（ヘッドレスで genuinely 可能な範囲）:

- 既存 `dev.ut.client.rt.RtSelfTest` を公開JAR（`java/build/libs/ultimate-transportation-1.0.0.jar`）＋ mc-intermediary ＋ lwjgl-vulkan 3.3.3 で実行。
  - 1回目（mc-named 併用）は intermediary/named 不一致で `NoClassDefFoundError: net/minecraft/class_4588`（環境設定ミス、製品バグではない）。
  - 2回目（mc-intermediary）: 検出成功（デバイス1台 llvmpipe type=CPU、RT拡張3種ありと表示）→ **フレーム dispatch＋読み戻し完了**。ただし **covered=0/256,000 px**、出力PNGは全面空色（ミスシェーダの空グラデーション相当）で、車両・地面へのヒットが1ピクセルもなかった。
  - 時間: 1回目 2,072ms（初期化込み）、2回目 11ms。**全ミスフレームの時間であり、RT描画性能・FPSの証拠にはならない**。
- 解釈: Vulkan RT パイプラインの生成・dispatch・読み戻し経路は llvmpipe 上で例外なく回った。しかしヒット0のため「RTで車両が描画できた」とは言えない。原因（ジオメトリ構築／カメラ／インスタンス変換／llvmpipe側の制約のいずれか）は今回切り分けていない。ソース編集禁止のため修正もしていない。
- **RTX 実機（RTコア搭載GPU）での実描画・性能・見た目は完全に未検証**。DLSS未対応（README記載どおり）。
- 実機確認手順: RTX機で F7 / `/utrt` 状態表示 → 車両近傍でRT有効化し、描画・影・反射・FPS・フォールバック（Iris併用時の自動待機含む）を確認。あわせて RtSelfTest のヒット0問題が実機でも出るか切り分けが必要。

## (7) FSR / フレーム生成 実FPS — 未検証

- GPUが無いため、実FPS・見た目・ゴーストの目立ち具合は測れない。llvmpipe でクライアントを回して得た FPS は実機指標にならず、数字を出すこと自体が誤解を招くため**測定していない**。
- 既存の検証済み範囲（過去記録、今回再実行なし）: FSR1 EASU/RCAS・FGワープ・深度コピーの全5シェーダを Xvfb+llvmpipe の OpenGL 3.3 でコンパイル・数値検証済み（`reports/session4-fsr.md` §3: EASU斜めエッジ MAE 3.03 vs バイリニア3.18、恒等ワープ MAE 0.0、+2°ワープ MAE 5.18 vs 無補正44.77 等）。ゲーム内有効化も確認済み（README）。
- 今回確認した静的事実: シェーダ5本が現行ツリーに存在（fsr_easu 8,720B / fsr_rcas 4,190B / ut_fg_reproject 3,909B / ut_fg_depth_copy 437B / fsr_fullscreen.vert 599B）。
- **未検証**: 実GPUでの FPS向上幅（プリセット別）、FG提示レート・滑らかさ、Sodium/Iris/RT併用時の挙動、動的対象のゴースト。
- 実機確認手順: 実GPU機で同一シーン・同一解像度で FSR OFF/Ultra/Quality/Balanced/Performance と FG OFF/高品質/パフォーマンスを切り替え、平均FPSと1% low、見た目を記録。

## (8) Bedrock — ロジック/パッケージング検証済み、実機未検証

- ロジックテスト: `bun bedrock/tests/logic-test.mjs`（Node不在のため bun 1.4.4 代用）→ **276チェック全合格、exit 0**（`ALL CHECKS PASSED`）。内訳は定義パリティ11車種、時刻表、信号、フリート退避、駅構造物、道路地形、EV/鍵、A*自動運転、タクシー状態機械、SNS、収納など22セクション。
  - 過去記録の「203件」（パック0.4.0時点）より増えているのは、0.5.x のタクシー/SNS等の追加チェック分。現行マニフェストは BP/RP とも **0.5.1**（READMEの「0.4.0/0.5.0」表記より新しい）。
  - 注意: 実行系が Node ではなく bun。テスト自体は `node:fs` 等の互換APIのみ使用し完走したが、「Nodeで実行した」とは書かない。
- JSON: BP/RP マニフェスト＋共通JSON2本、パースOK。
- `.mcaddon`（`ultimate-transportation.mcaddon`、38,449 bytes）: 5エントリ（BP manifest/main.js/en_US.lang、RP manifest/en_US.lang）、`testzip` 整合OK、**全5ファイルが現行ソースとバイト一致**（main.js 126,673 bytes）。再パッケージは不要だったため実施していない。
- エンティティ検査（簡易）: `main.js` 内の `spawnEntity|addEntity|EntityType` 一致は1件のみで、冒頭コメント「spawnEntity（を使わない）」の記述。実コードのエンティティ生成はなし。
- **未検証**: 実機（PC/モバイル/コンソール）でのロード・描画・操作、Realms での動作、Script API の実挙動（ウォッチドッグ、Dynamic Properties 上限の実機挙動含む）。ロジックテストはスタブ環境の純ロジック検証であり、実機保証ではない。

## (8) Horizon — cargo test 検証済み、実機未検証

- `cargo test --workspace`（cargo/rustc 1.75.0）→ **120/120 合格、0失敗、警告0**。
  - ut-core 105、ut-horizon-adapter 10、ut-render 5、doc-test 0×3。
  - README/CHANGELOG の「119件」より1件多い（現行ツリー実測が120件。ドキュメント更新は本タスク範囲外のため未編集）。
- **未検証**: Horizon 実機での MOD ロード・描画・実ブロック読み取り。ブロッカーは2点: (1) このVMに Horizon 本体がない。(2) `horizon/horizon-mod.toml` の `[native]` コミットピン（horizon / mixins）が全ゼロのプレースホルダで、そのままでは実機に読み込めない（ファイル内にも明記）。アダプタは mod_api 形状を模した雛形のまま。

## 触っていないもの

- ソースファイル一切未編集（Java/Bedrock/Horizon とも）。`docs/LIMITATIONS.md` / `CHANGELOG.md` 未編集。
- 成果物は本レポートのみ。RTセルフテストPNGは `/tmp/ut-rt-selftest-20261215.png`（全面空色、リポジトリ外）。
- cargo のビルド成果物は `horizon/target/` 内（既存ディレクトリ）。
