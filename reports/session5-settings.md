# 改善セッション5 Team G2（設定GUI＋影Mod互換）報告書

## 結論

- 設定はGUIメイン化：新規バニラ画面 `UtSettingsScreen` がModの全ユーザー向け設定をカバーし、全コントロールが既存コマンドと同じ裏側の状態（GfxSettings / OreUi / サーバー側TpModeSettings）を駆動する。コマンド類はフォールバックとして全て残存。
- Iris互換：シェーダーパック使用中は、フレームバッファを奪い合う3機能（FSR 1リダイレクト / UTフレーム生成 / Vulkan RTサイドパス）が自動でスタンドダウンする。車両のカスタム描画自体はコード検査上Irisと競合しない構造（後述）。
- 検証：担当4ファイル＋依存ソース一式を named クラスパスで javac スポットチェック → **エラー0**。実機（Iris導入クライアント）での動作確認は未実施（統合者の同梱テストに委ねる）。

## 1. 設定画面（UtSettingsScreen / UtSettingsAccess、新規）

配置: `java/src/client/java/dev/ut/client/screen/UtSettingsScreen.java`、`UtSettingsAccess.java`

### カバー範囲と裏側の状態（配線）

| GUIコントロール | 裏側の状態 | 永続化 | 対応コマンド |
|---|---|---|---|
| ラスタ描画強化 ON/OFF | `GfxSettings.setEnhanced` | graphics.properties | `/utgfx on|off`、F8 |
| 接触シャドウ / 光だまり / ガラス表現 | `GfxSettings.setShadows/setPools/setGlass` | 同上 | `/utgfx shadows|pools|glass` |
| 描画品質（高/バランス/パフォーマンス循環） | `GfxSettings.setQuality` | 同上 | `/utgfx quality` |
| FSR 1（OFF/Ultra/Quality/Balanced/Performance循環） | `GfxSettings.setFsrPreset` | 同上（fsr.preset） | `/utgfx fsr`、F9 |
| UTフレーム生成（OFF/高品質/パフォーマンス循環） | `GfxSettings.setFgMode` | 同上（fg.mode） | `/utgfx fg`、F10 |
| RTX要求 ON/OFF | `GfxSettings.setRtRequested`（表示は生値 `rtRequestedRaw()`、後述） | 同上（rt.requested） | `/utrt on|off`、F7 |
| RTスケール（0.25/0.5/0.75/1.0循環） | `GfxSettings.setRtScale` | 同上（rt.scale） | `/utrt scale` |
| OreUI ON/OFF | `OreUi.setEnabled` | oreui properties | `/utoreui on|off` |
| 自動運転テレポートモード ON/OFF | サーバーコマンド `/ut tpmode on|off` をチャットコマンドとして送信（状態の実体はサーバー側 `TpModeSettings`） | ランタイムのみ（既存仕様どおり再起動でOFF） | `/ut tpmode` |
| RT状態 / FSR・FG状態（読み取り専用テキスト） | `RtBridge.stateLabel()` / `FsrRuntime.describe()` / `FgRuntime.describe()` | ― | `/utrt`、`/utgfx` |
| Iris状態（読み取り専用テキスト） | `IrisCompat.statusLine()` | ― | ― |
| Web UIバックエンド（読み取り専用テキスト） | `WebUi.backend()` の実体クラス名→表示名マッピング＋`WebUi.isAvailable()` | ― | 切替は Team W2 の `/utweb`（本画面では変更しない） |

- テレポートモードの表示はクライアント側ミラー。開いた時点でシングルプレイなら実状態（同一JVMの `TpModeSettings`）から再同期する。マルチプレイでは「このクライアントが最後に設定した値」を表示し、サーバーのチャット応答が常に正。ワールド外ではボタン無効（「ワールド内のみ」表示）。
- ボタンラベルは押下のたびにその場で更新（画面再構築なし。NaviScreenと同じ方式）。「閉じる」は親画面に戻る。
- 調査結果：永続化されるクライアント設定は graphics と oreui の2ファイルのみ（configDir利用箇所を全grepで確認）。よって「既存の永続化設定」は上記で全てカバー済み。

### アクセス経路

1. **`/utsettings` クライアントコマンド**（主経路。タイトル画面からも可）
2. **キーバインド「設定画面を開く」**（`key.ultimate_transportation.settings`、**デフォルト未割り当て**）。理由：Mod既存キーは G/O/K/R/X/V/B/H/U/N/C と F7–F10 を使用済みで、残るFキーはバニラのデバッグ行と衝突するため。ユーザーが Options→キー設定で自由に割り当て可能。lang（ja/en）にキー名を追加済み。
3. 車両操作画面へのボタン追加は**見送り**：実際に使われる操作画面は WebScreens 経由（Team W2/S の領域）で、バニラ側 `VehicleControlScreen` は担当外ファイルのため触らない判断。統合者が望めば1ボタンの追加は容易。

登録は `GfxSettings.register()` 末尾の marked フック（`// session5-settings`）から `UtSettingsAccess.register()` を呼ぶ形にし、他チームのファイルは無変更。

### GfxSettings への marked 編集（全て `// session5-settings`）

- `rtRequestedRaw()` を追加（生の保存値。GUI・表示用）。
- 実効ゲート3点に Iris スタンドダウンを折り込み（下記§2）：`fsrEnabled()`、`fgEnabled()`、`rtRequested()` の各1行。保存値・セッター・永続化は無変更。
- `register()` 末尾に UtSettingsAccess 登録フックを追加。

## 2. Iris互換（IrisCompat、新規）

配置: `java/src/client/java/dev/ut/client/render/IrisCompat.java`

### 検出

- 導入判定：`FabricLoader.isModLoaded("iris")`。
- パック使用判定：Iris の安定API v0 `net.irisshaders.iris.api.v0.IrisApi.getInstance().isShaderPackInUse()` を**リフレクションのみ**で呼ぶ（コンパイル時・実行時のハード依存なし）。ダウンロードした実物 jar（下記）で `javap` により当該メソッドの存在を確認済み。
- ポーリングは最大1回/秒（`standDown()` 内でキャッシュ）。状態遷移はログに記録。
- Iris導入済みなのにAPI照会に失敗した場合は**保守的にスタンドダウン**（照会できないシェーダーパイプラインは有効扱い）。

### スタンドダウン設計

- 3機能は全て毎フレーム GfxSettings のアクセサを参照する（grepで全呼び出し箇所を確認：FsrRuntime→`fsrEnabled()`、FgRuntime→`fgEnabled()`、RtBridge→`rtRequested()`）。この3アクセサに `&& !IrisCompat.standDown()` を折り込むことで、ランタイム側のコード変更ゼロで一括停止できる単一チョークポイントにした。
- 保存された設定値は一切変更しない。パックを切れば設定どおりに自動で復帰する。
- パック有効化を検出し、かつ実際にどれかの機能が要求ONだった場合のみ、セッション中1回だけチャット通知（「競合回避のため自動停止、設定値は保持」）＋常時ログ。
- 設定画面には Iris 状態行と、FSR/FG 状態行の「Iris検出のため停止中」表示がある。

### 車両描画が Iris 下でも壊れない根拠（コード検査）

- `VehicleRenderer` は `WorldRenderEvents.AFTER_ENTITIES` で `commandQueue().submitCustom(matrices, RenderLayers.debugQuads(), …)` によりワールドパスへ頂点を提出するのみ。フレームバッファの取得・切替・生GL状態操作は描画パスに存在しない（grep確認）。
- 深度・ブレンド等の状態はバニラのレンダーレイヤー（debugQuads）が管理し、Iris はバニラレイヤーをシェーダーパイプライン側で処理するため、提出型の描画はそのまま通る。
- 唯一フレームバッファに触るのは RT キャプチャ経路（RecordingConsumer→RtBridge）で、これは §2 のスタンドダウン対象そのもの（RtBridge が `rtRequested()` ゲートで停止）。
- 注意点（未検証）：Iris の影パス（shadow pass）では AFTER_ENTITIES の描画が影マップに含まれるかは Iris 側仕様次第。車両が影を落とす/落とさないの見た目は実機確認が必要（壊れる類の問題ではない）。

### 統合者向け：同梱テスト用 Iris

- バージョン：**Iris 1.10.8+1.21.11-fabric**（1.21.11向け最新リリース、2026-09-29公開）
- ファイル：`iris-fabric-1.10.8+mc1.21.11.jar`（2,807,718 バイト、SHA-1 `acfbe6d065b6c35d85c14da04d35e073363f3acf` ― Modrinth公式ハッシュと一致を実測）
- URL：https://cdn.modrinth.com/data/YL57xq9U/versions/ka9PDlsN/iris-fabric-1.10.8%2Bmc1.21.11.jar
- 配置先（取得済み）：`/tmp/ut-iris/iris-fabric-1.10.8+mc1.21.11.jar`（Mod の libs には入れていない。/tmp は揮発するので統合時は再DL推奨）
- 依存：Sodium が必須（Modrinth の依存定義で required）。同梱テストは Iris + Sodium + 本Mod の3点構成になる。適当なシェーダーパック（例：Complementary/BSL 等、1.21.11対応のもの）を別途用意し、パックON/OFF両方で確認すること。
- 確認観点：①パックONで FSR/FG/RT が停止しチャット通知が1回出る ②車両が正常描画される ③パックOFFで設定どおり復帰 ④FSR使用中にパックを有効化してもフレームが壊れない。

### Sodium互換

- 本チームの変更は Sodium の有無に一切依存しない（検出は情報表示のみ）。セッション3/4で確認済みの Sodium 同梱（0.8.14 / 1.21.11）は回帰しない設計。なお Iris 1.10.8 の変更履歴は「最新Sodium対応の修正」を謳っており、同梱テスト時は Sodium の版にも注意。

## 3. 検証状況

- javac スポットチェック：担当4ファイル（IrisCompat / GfxSettings / UtSettingsAccess / UtSettingsScreen）を、依存ソースを sourcepath で引きながら named クラスパス（`~/workspace/utbuild-route` の mc-named.jar＋libs＋api-named＋META-INF/jars）でコンパイル → **エラー0**。（注：`/tmp/utbuild` はVM再起動で消えていたため、同等に再構築済みの utbuild-route を使用。統合ビルドが最終確認。）
- lang JSON（ja/en）：パース確認OK。
- Iris jar：サイズ・SHA-1 を Modrinth 公式値と照合OK。IrisApi のメソッド存在を javap で確認OK。

## 4. リスク・未検証・申し送り

- **未検証（実機）**：設定画面の実表示・操作、Iris＋シェーダーパック実機でのスタンドダウン発動と描画、パック切替時の復帰、影パスでの車両の見た目。いずれも統合者のクライアント確認待ち。
- **Team W2 との接点**：Webバックエンド状態行は現行 `WebUi.backend()` / `isAvailable()` に依存。W2 が WebUi のAPI（メソッド名や戻り値）を変えた場合、この1メソッド（`UtSettingsScreen.webBackendLine`）の追随が必要。バックエンド表示名はクラス単純名マッピング（UtWebBackend→内蔵エンジン、RinkuWebBackend→Rinku、Mcef系→MCEF、未知はクラス名そのまま）なので、W2 がクラス名を大きく変えない限り表示は嘘にならない。
- **fabric.mod.json**：`suggests` に iris / sodium を足すと好適だが担当外ファイルのため未変更。統合者判断に委ねる。
- **OreUI有効時**：本画面は Mod 自身の画面（`OreUi.isOwnScreen` で dev.ut.* は再スキン対象外）のため、OreUI ON でもバニラ見た目のまま開く（仕様どおり）。
- 小画面（GUIスケール大）では設定画面の下部がはみ出す可能性が残る（行間を詰めた設計だが実機未確認）。
- エンティティは使用していない。manual-build / サーバーテストは実行していない（ルールどおり）。mixin は追加していない（refmap 問題は発生しない）。
