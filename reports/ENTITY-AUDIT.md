# エンティティ使用検査 (ENTITY AUDIT)

再実施9（セッション9: インフラの実地検証）の結果も**実コード一致 0 件**。対象は全ソース（Java/Rust/Bedrock/共通）＋セッション9の検証ドライバ（`drive9.sh`）。本セッションの新規コード（Java `RouteNetwork` / `InfraManager`、`InfraSyncPayload`、クライアント `ClientInfraStore` / `InfraRenderer`）の "entity" 言及は `InfraManager` 内の `ServerPlayerEntity`（プレイヤー本人。同期送信先と乗客の再配置先として参照するのみ）のみ。信号・発車ボードはサーバー側データ＋クライアント独自描画（debugQuads＋テキスト描画コマンド）でのみ存在し、ワールド内にゲームオブジェクトを生成していない。パターン1の唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。Bedrock のエンティティ定義ファイルも 0 件のまま。

再実施8（割り込みセッション: 道路車両の作り込み）の結果も**実コード一致 0 件**。対象は全ソース（Java/Rust/Bedrock/共通）。本セッションで全面改訂した道路レンダラー（`VehicleRenderer.java` の drawRoad / drawCar / drawBus 系）の "entity" 言及はクラス冒頭の禁止宣言コメントのみで、描画は従来どおり WorldRenderEvents + debugQuads への頂点投入のみ。パターン1の唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。パターン3の一致は `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（プレイヤー座標アクセサ）、スポーン時のフィードバック文（no entity created）、初期化ログ（entity-free transport）のみ。Bedrock のエンティティ定義ファイルも 0 件のまま。実行時の裏付けとして、本セッションでもバスのスポーン時に「Spawned ut:city_bus as data object … (no entity created)」が表示された。生ログは `reports/ENTITY-AUDIT-raw.txt`（本セッション分を追記）。

再実施7（セッション8: マルチプレイ同期の検証）の結果も**実コード一致 0 件**。対象は全ソース＋セッション8の新規検証ドライバ（`pyprobe2.py`、`run-mp8b-server.py`。いずれもネットワークプロトコルの検証用でゲームコードではない）。実行時の裏付けとして、マルチプレイ時もスポーンは「data object (no entity created)」であり、車両がエンティティ ID を持たないことをサーバーログで確認した（ログイン時に割り当てられるエンティティ ID はプレイヤー本人のもの）。生ログは `reports/ENTITY-AUDIT-raw.txt`（セッション8分を追記）。

実施: 2026-11-18（初回）/ 再実施: 2026-11-18 継続セッション（新規追加コード含む全ソース）/ 再実施2: 2026-11-18 継続セッション3（Java `FlightModel` / `MarineModel` と `VehicleManager` の垂直チャンネル配線を追加した全ソース）/ 再実施3: 2026-11-18 継続セッション4（`/ut help` 追加後の全ソース + クライアント検証ドライバ）/ 再実施4: 2026-11-18 継続セッション5（ワールド内検証で修正した `UltimateTransportationClient.java` / `UltimateTransportation.java` / `VehicleManager.java` を含む全ソース + ワールド内検証ドライバ）/ 再実施5: 2026-11-18 継続セッション6（drag 較正・チャンクガード・水面走査・座席定義・G画面色修正後の全ソース + セッション6の検証ドライバ `drive6.sh` / `start-mp-client.sh` / `run-mp-test.py`）/ 方法: 全ソースへの grep 検査（生ログ: `reports/ENTITY-AUDIT-raw.txt` ※最新実行分）

再実施6（セッション7: モデル作り込み）の結果も**実コード一致 0 件**。セッション7で全面改訂した `VehicleRenderer.java` の "entity" 言及はクラス冒頭の禁止宣言コメント（no EntityRenderer, no display entities, no armor stands）のみで、描画は従来どおり WorldRenderEvents + debugQuads への頂点投入のみ。パターン1の唯一の一致も Bedrock `main.js` の禁止宣言コメントのみ。検証ドライバ `drive7.sh` にも一致なし。Bedrock のエンティティ定義ファイルも 0 件のまま。生ログは `reports/ENTITY-AUDIT-raw.txt`（セッション7分を追記）。

再実施5の結果も**実コード一致 0 件**。パターン1の唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。セッション6で変更したコード（`VehicleState` の drag 計算、`VehicleManager` の水面走査とチャンクガード、`VehicleDefinition` の座席データ、`VehicleControlScreen` の色定数、Rust `vehicle.rs` の drag 計算）は座標・物理計算と表示色のみで、エンティティ生成パターンは含まれていない。検証ドライバ3件にもパターン一致は無し。実行時の裏付けとして、セッション6でもスポーン時のフィードバック文（no entity created）と、車両がエンティティIDを持たないデータオブジェクトとして一覧表示されることを確認している。

再実施4の結果も**実コード一致 0 件**。パターン1の唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。セッション5で変更した3ファイル中の "entity" は、いずれも禁止宣言コメントと初期化ログ文字列（`entity-free transport`）のみ。検証ドライバ（`start-world-client.sh`、xdotool 操作）はゲームコードではなく、パターン一致も無し。なおセッション5では実クライアントのワールド内で車両がデータオブジェクトとして生成・描画・走行したことを画面とログで確認しており（`reports/TESTS.md` セッション5追記）、実行時にもエンティティが生成されていないことは spawn 時のフィードバック文（no entity created）と車両がエンティティIDを持たないデータオブジェクトとして一覧表示されることからも裏付けられる。

再実施3の結果も**実コード一致 0 件**。一致は Bedrock `main.js` の禁止宣言コメントと、`UtCommands.java` のヘルプ文・スポーン時フィードバック文（「no entity is ever created」等の宣言文）のみ。検証ドライバ（Python）はゲームコードではなく、パターン一致も無し。

再実施2の結果も**実コード一致 0 件**（一致は Bedrock `main.js` と `VehicleManager.java` の禁止宣言コメントのみ）。新規の航空/水上コードは座標計算のみで、エンティティ生成パターンは含まれていない。

再実施時の追加対象: Rust `flight.rs` / `marine.rs` / `signal.rs`、Java `dev.ut.infra` パッケージ（SignalLogic / DepartureBoard / Station）、Bedrock 発車案内ロジック。**再実施結果も実コード一致 0 件**（一致は Bedrock の禁止宣言コメントのみ）。新規コードにエンティティ生成パターンは含まれていない。

## 検査1: エンティティ生成・登録パターンの検索

パターン: `spawnEntity|EntityType.|ArmorStand|DisplayEntity|TextDisplay|ItemDisplay|BlockDisplay|Minecart|BoatEntity|registerEntity|EntityBuilder|summon`

**結果: 実コードでの一致 0 件。** 唯一の一致は Bedrock `main.js` のコメント（「Nothing in this file calls spawnEntity」という禁止宣言文）。

## 検査2: Bedrock パック内のエンティティ定義ファイル

**結果: 0 件。** ビヘイビアーパックにもリソースパックにもエンティティ定義（`entities/` フォルダ、`*.entity.json`）は存在しない。

## 検査3: "entity" という語の出現箇所の精査

一致したのは以下のみで、いずれも車両へのエンティティ使用ではない:

- `ServerPlayerEntity`（Java）: **プレイヤー本人**の型。プレイヤーは利用者であり車両ではない。乗車はバニラの乗車機構を使わず、毎tickプレイヤーを座席座標へテレポートする独自方式。
- `getEntityPos()`（Java）: プレイヤーの現在座標を取得するアクセサ（1.21.11 yarn での `getPos()` の改名）。座標を読むだけで、エンティティの生成・操作ではない。
- `WorldRenderEvents.AFTER_ENTITIES`（Java）: Fabric の描画イベント名（「エンティティ描画の後に自前描画を行う」フック）。エンティティを生成・描画するものではない。
- 各ファイル冒頭の禁止宣言コメント。

## 結論

3環境すべての実装において、車両は純粋なデータオブジェクトであり、カスタムエンティティ・既存乗り物エンティティ・アーマースタンド・ディスプレイエンティティ等の生成コードは存在しない。

## 再実施10（航空・水上作り込みセッション、2026-11-19）

前任セッションが実装した `VehicleRenderer.java` の航空（drawPlane / drawPlaneInterior）・水上（drawFerry 系9メソッド）分岐を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw-airwater.txt`。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（"entity" の出現精査）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、`WorldRenderEvents.AFTER_ENTITIES`（描画イベント名）、禁止宣言コメント、初期化ログ文字列のみ。新規の航空・水上描画コードは頂点投入のみで、エンティティ生成・登録パターンは含まれていない。

**再実施10の結果も実コード一致 0 件。**

## 再実施11（セッション10: Bedrock版の拡充、2026-11-19）

セッション10で全面拡充した Bedrock `main.js`（車両7種化、信号ロジック移植、模擬運行、フォーム拡充）を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施11分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。
- Bedrock 固有の追加検査（`spawnEntity` / `summon` / `spawnParticle` / `.spawn(`）: 一致は同じ禁止宣言コメントのみ。車両は従来どおり Dynamic Properties のデータ＋ブロック再配置のみで表現され、新規の飛行機・フェリーもブロックパターンで描画される。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（Bedrock `main.js` 内の "entity" 出現）: 冒頭の禁止宣言コメント（2箇所）のみ。新規コード（信号・模擬運行・フォーム）はデータ計算とフォーム表示のみ。

**再実施11の結果も実コード一致 0 件。**

## 再実施12（セッション11: Horizon/Rust側の拡充、2026-11-19）

セッション11で新規追加した Rust コード（ut-core `network` / `autopilot`、signal 拡張、スナップショット永続化、アダプタの自動運転配線）を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施12分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。
- Rust 固有の追加検査（`spawn` / `summon`）: 一致は `TransportWorld::spawn`（純粋データである `VehicleState` を HashMap へ登録するコア内部API。ゲームエンティティの生成ではない）と、その呼び出し・禁止宣言コメントのみ。新規モジュール（network / autopilot）は座標計算と状態機械のみで、生成パターンは含まれていない。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（新規・変更ファイル内の "entity" 出現）: 禁止宣言コメントのみ（autopilot の「no entity or rider mechanism」、アダプタの「never attached to any vehicle entity」等）。

**再実施12の結果も実コード一致 0 件。**

## 再実施13（修正・再検証ラウンド、2026-11-19）

本ラウンドで変更した Java `VehicleControlScreen.java`（G画面のレイアウト修正のみ）と新規検証ドライバ `drive-fix.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施13分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `VehicleControlScreen.java` と `drive-fix.sh` のいずれにも出現なし。
- 実行時の裏付け: 本ラウンドでもスポーンのたびに「Spawned … as data object … (no entity created)」が表示された（編成用2両・バス）。

**再実施13の結果も実コード一致 0 件。**

## 再実施14（追加の磨き込みセッション、2026-11-19）

本セッションで変更・追加した Java コード（`InfraManager` の実到着予測と永続化、新規 `InfraPersistentState`、入力受信の stopHold 対応、`VehicleState` / `VehicleManager` / `UtCommands` の stop 改善、`VehicleRenderer` の計器プレート位置変更）と新規検証ドライバ `drive-polish.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施14分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: 禁止宣言コメント、初期化ログ文字列、スポーン時のフィードバック文（"(no entity created)"）のみ。`InfraManager` / `InfraPersistentState` / `VehicleRenderer` / `drive-polish.sh` には出現なし。新規の永続化は NBT データのみで、エンティティ生成・登録パターンは含まれていない。
- 実行時の裏付け: 本セッションでもスポーンのたびに「Spawned … as data object … (no entity created)」が表示された（検証用 city_car）。

**再実施14の結果も実コード一致 0 件。**

## 再実施15（セッション12: 総合テストとリリース準備、2026-11-19）— 最終回

リリース前の最終監査として、全ソース（Java/Rust/Bedrock/共通）＋本セッションの新規検証ドライバ `drive-final.sh` へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施15分を追記）。本セッションでゲームコードの変更は行っていない（ビルド・回帰・ドキュメントのみ）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（"entity" の出現精査）: 全44件の内訳は `ServerPlayerEntity`（プレイヤー本人）20件、`getEntityPos()`（座標アクセサ）8件、`WorldRenderEvents.AFTER_ENTITIES`（描画イベント名）、禁止宣言コメント、スポーン時のフィードバック文（"(no entity created)"）、初期化ログ（"entity-free transport"）、`fabric.mod.json` の説明文のみ。車両へのエンティティ使用にあたる一致は無い。
- 実行時の裏付け: 本セッションのワールド内スモーク確認でも、スポーン時に「Spawned ut:city_car as data object … (no entity created)」が表示され、`/ut list` で車両がエンティティIDを持たないデータオブジェクトとして表示された。

**再実施15（最終回）の結果も実コード一致 0 件。初回から最終回まで、全15回の監査すべてで実コード一致 0 件を維持した。**

## 再実施16（セッション13: 複数路線化、2026-11-19）

本セッションで変更・追加したコード（`RouteNetwork` の一般化と特急線追加、`InfraManager` の複数路線対応と永続化 v2、`UtCommands` の文言更新、クライアント `InfraRenderer` のボード行レイアウト拡張）と新規検証ドライバ（`drive13.sh`、`run-server-test-line2.py`）を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施16分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `UtCommands` のヘルプ文とスポーン時フィードバック文（"(no entity created)"）のみ。新規・変更したインフラコード（`RouteNetwork` / `InfraManager`）の言及は `ServerPlayerEntity`（プレイヤー本人。同期送信先と乗客の再配置先として参照するのみ）だけで、信号・ボード・自動運転はサーバー側データ＋クライアント独自描画のみで存在する。
- 実行時の裏付け: 本セッションでも特急線用列車のスポーン時に「Spawned ut:commuter_train_front as data object … (no entity created)」が表示された。

**再実施16の結果も実コード一致 0 件。**

## 再実施17（セッション14: 駅構造物の実体化、2026-11-19）

本セッションで新規・変更したコード（新規 `StationBuilder`、`InfraManager` の建築済み駅管理とホームドア同期、`InfraSyncPayload` のホームドアエントリ追加、`UtCommands` の build/clear 追加、クライアント `ClientInfraStore` / `InfraRenderer` のホームドア描画）と新規検証ドライバ `drive14.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施17分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive14.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、禁止宣言コメント、スポーン時のフィードバック文（"(no entity created)"）のほか、本セッションで新規に `SignBlockEntity` / `SignText`（`StationBuilder`）が出現した。これは**看板ブロックに文字を持たせるためのバニラのブロックエンティティ（タイルエンティティ）**であり、ワールド内にスポーンするエンティティ（EntityType を持つアクター）ではない。駅名看板は通常のブロック設置APIで置いたオークの看板ブロックそのもので、その文字データの保持先がこのクラスというだけである。車両・装飾へのエンティティ使用にはあたらない。
- 駅構造物はすべて通常のブロック設置（`ServerWorld.setBlockState`）で配置され、ホームドアは信号・案内板と同じ独自描画パネル（同期データ＋クライアント描画）で、ブロックでもエンティティでもない。
- 実行時の裏付け: 本セッションの建築・除去はすべてチャットのフィードバック件数（配置 1,154 ブロック等）で確認され、エンティティ生成を伴う表示は一切なかった。

**再実施17の結果も実コード一致 0 件。**

## 再実施18（セッション15: 道路車両の地形追従＋簡易衝突、2026-11-19）

本セッションで変更したコード（`VehicleManager` の道路物理＝地形サンプリング・経路ブロッキング・車両同士のSAT重なり判定、`VehicleState.seatWorldPosition` の道路 pitch 対応、クライアント `VehicleRenderer` の道路 pitch 回転）と新規検証ドライバ `drive15.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施18分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive15.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人）と禁止宣言コメントのみ。本セッションの新規コード（地形サンプリング・衝突判定・pitch 適用）はブロック状態と当たり形状の読み取りと座標計算のみで、"entity" への言及自体が無い。
- 実行時の裏付け: 本セッションでもスポーン時に「Spawned … as data object … (no entity created)」が表示された。検証用コースは通常のブロック設置（/fill）のみで建設した。

**再実施18の結果も実コード一致 0 件。**

## 再実施19（セッション16: 同一路線の複数列車同時運行、2026-11-19）

本セッションで変更したコード（`InfraManager` の複数列車対応＝span 化・閉塞/間隔の上限計算・発車ガード・退避/譲り・永続化 v3、`UtCommands` のヘルプ文）と新規検証ドライバ `drive16.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施19分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive16.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人。同期送信先と乗客の再配置先として参照するのみ）と、ヘルプ文・スポーン時フィードバック文（"(no entity created)"）のみ。本セッションの新規コード（列車区間の計算・信号現示の参照・状態遷移）はすべて弧長とデータ上の状態だけで完結し、エンティティへの言及自体が無い。
- 実行時の裏付け: 本セッションでも2本目の列車のスポーン時に「Spawned ut:commuter_train_front as data object … (no entity created)」が表示された。

**再実施19の結果も実コード一致 0 件。**

## 再実施20（セッション17: 新車種の追加＝貨物トラック、2026-11-19）

本セッションで変更したコード（`VehicleDefinition` への `ut:freight_truck` 定義追加、クライアント `VehicleRenderer` の drawRoad 振り分け＋drawTruck/drawTruckInterior、共通データ `common/vehicle-definitions.json`）と新規検証ドライバ `drive17.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施20分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive17.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `VehicleDefinition.java` と `VehicleRenderer.java` の冒頭の禁止宣言コメント、および共通 JSON のコメント（"No entity is involved anywhere"）のみ。本セッションの新規コード（車両定義データと描画ジオメトリ）はエンティティへの言及自体が無い。
- 実行時の裏付け: 本セッションでもスポーン時に「Spawned ut:freight_truck as data object … (no entity created)」が表示された。

**再実施20の結果も実コード一致 0 件。**

## 再実施21（セッション18: 駅の旅客案内の拡充、2026-11-19）

本セッションで変更したコード（`InfraManager` の遅延計測＝Auto.delayS/departHeld、到着予測 simulateArrival/predictArrivalS、bestDeparture 化、ボード行への遅延付記、liveStatus の接近表示、status への遅延注記）と新規検証ドライバ `drive18.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施21分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive18.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（変更ファイル内の "entity" 出現）: `InfraManager` 内の `ServerPlayerEntity`（プレイヤー本人。同期送信先と乗客の再配置先として参照する既存箇所のみ）。本セッションの新規コード（遅延の蓄積・到着シミュレーション・文字列生成）は弧長・速度・状態遷移とテキストだけで完結し、"entity" への言及自体が無い。
- 実行時の裏付け: 本セッションでは車両のスポーンを行っていない（既存の自動運転列車のみで検証）。接近・遅延の表示はすべてサーバー側のデータ計算＋既存の同期ペイロード（文字列行）＋クライアント描画で、ワールド内にゲームオブジェクトを生成していない。

**再実施21の結果も実コード一致 0 件。**

## 再実施22（最終回帰2・最終回、2026-11-19）

最終成果物の状態で、セッション13〜18と追随アップデート（Bedrock/Horizon）を含む全ソース（Java/Rust/Bedrock/共通）へ最終検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施22分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。
- Bedrock 追加検査（`spawnEntity` / `summon` / `spawnParticle` / `.spawn(`）: 同じ禁止宣言コメントのみ。
- Rust 追加検査（`spawn` / `summon`）: `TransportWorld::spawn`（純粋データ `VehicleState` の HashMap 登録API。再実施12で精査済み）と、その呼び出し・テスト・禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（"entity" 出現の精査）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、`SignBlockEntity` / `SignText`（看板ブロックの文字保持用ブロックエンティティで、スポーンされるエンティティではない。セッション14で明記済み）、禁止宣言コメント、ヘルプ文・スポーン時フィードバック文（no entity created）、初期化ログ（entity-free transport）、描画イベント名のみ。新規コード（セッション13〜18・追随分）にもエンティティ生成・登録パターンは含まれていない。
- 実行時の裏付け: 本回の専用サーバー回帰でも初期化ログ「entity-free transport」と定義8件のロードを確認。車両は従来どおりエンティティIDを持たないデータオブジェクトとして扱われる。

**再実施22（最終回）の結果も実コード一致 0 件。監査は初回から最終回まで全22回すべて実コード一致 0 件で終了。**

## 再実施23（セッション19: 路面電車の追加、2026-11-19）

本セッションで変更したコード（共通データ `common/vehicle-definitions.json` への `ut:tram` 追加、Java `VehicleDefinition` への同定義追加、クライアント `VehicleRenderer` への drawTram 系の専用描画一式）と新規検証ドライバ `drive19.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施23分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive19.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（"entity" 出現）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、`WorldRenderEvents.AFTER_ENTITIES`（描画イベント名）、各ファイル冒頭の禁止宣言コメント（`VehicleRenderer` 冒頭の "no EntityRenderer, no display entities, no armor stands" を含む）、ヘルプ文・スポーン時フィードバック文（no entity created）、初期化ログ（entity-free transport）、共通 JSON のコメント（"No entity is involved anywhere"）のみ。本セッションの新規コード（路面電車の定義データと描画ジオメトリ）はエンティティへの言及自体が無い。
- 実行時の裏付け: 本セッションでも路面電車のスポーン時に「Spawned ut:tram as data object … (no entity created)」が表示された（テストコース・環状線の2回とも）。

**再実施23の結果も実コード一致 0 件。**（監査は再実施22で「最終回」と記録したが、セッション19の追加に伴い再実施した。全23回すべて 0 件。）

## 再実施24（セッション20: リニア新幹線の追加、2026-11-19）

本セッションで変更したコード（共通データ `common/vehicle-definitions.json` への `ut:maglev_shinkansen` 追加、Java `VehicleDefinition` への同定義追加、クライアント `VehicleRenderer` への drawMaglev 系の専用描画一式）と新規検証ドライバ `drive20.sh` を含む全ソース（Java/Rust/Bedrock/共通）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施24分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive20.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- Bedrock 追加検査: 禁止宣言コメントのみ。Rust 追加検査: `TransportWorld::spawn`（純粋データの HashMap 登録API、精査済み）、アダプタのテスト用ヘルパー `spawn_train`、禁止宣言コメントのみ。
- 検査3（変更ファイル内の "entity" 出現）: `VehicleRenderer.java` 冒頭の禁止宣言コメントと `VehicleDefinition.java` 冒頭の宣言文のみ。本セッションの新規コード（リニアの定義データと描画ジオメトリ）はエンティティへの言及自体が無い。
- 実行時の裏付け: 本セッションでもリニアのスポーン時に「Spawned ut:maglev_shinkansen as data object … (no entity created)」が表示された（デッキ上・環状線上の2回とも）。

**再実施24の結果も実コード一致 0 件（全24回すべて 0 件）。**

## 再実施25（割り込みセッション: 車の自動運転・道路/駐車/充電ブロック・EV化・充電・鍵 + リニア500 km/h化、2026-11-19）

本セッションの新規・変更コード（Java `dev.ut.block.UtBlocks`（道路/駐車/充電器ブロック＋車両キーアイテム）、`dev.ut.road.RoadDriveManager`（道路自動運転）、`DestinationListPayload` / `DriveGoPayload`、クライアント `DestinationMapScreen`、コマンド・同期・G画面の拡張、リニアの最高速度変更）を含む全ソース（Java/Rust/Bedrock/共通）と新規検証ドライバ `drive21.sh` へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施25分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。新規ドライバ `drive21.sh` にも一致なし。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- Bedrock 追加検査: 禁止宣言コメントのみ。Rust 追加検査: `TransportWorld::spawn`（純粋データの HashMap 登録API、精査済み）、アダプタのテスト用ヘルパー `spawn_train`、禁止宣言コメントのみ（セッション22側の並行作業分を含む現行ツリーで確認）。
- 検査3（本セッションの新規・変更ファイル内の "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、禁止宣言コメント、初期化ログ（entity-free transport）のみ。新規ファイル（UtBlocks / RoadDriveManager / 両ペイロード / DestinationMapScreen）にはエンティティへの言及自体が無い。
- **ブロックエンティティについて明記**: 本セッションの新規ブロック（道路・駐車・充電器）は**ブロックエンティティを一切使っていない**（通常の `Block` ＋ `BlockItem` のみ。充電判定はサーバー側の tick で周囲ブロックを読む方式）。`java/src` 全体の BlockEntity 一致はセッション14の駅名看板用 `SignBlockEntity`（バニラ看板の文字保持用でスポーンされるエンティティではない、既出）のみ。
- 実行時の裏付け: 本セッションでもスポーン時に「Spawned ut:city_car as data object … (no entity created)」が表示された（複数回）。鍵は通常のアイテムであり、エンティティではない。

**再実施25の結果も実コード一致 0 件（全25回すべて 0 件）。**

## 再実施26（セッション23: 最終完全チェック・最終回、2026-11-19）

最終成果物の状態で、セッション19〜22・割り込みセッション・セッション21の変更を含む全ソース（Java/Rust/Bedrock/共通）と検証ドライバ（`java/client-test/*.sh`、`java/server-test/*.py`、セッション21の `drive-s21.sh` / `run-s21-maglev.py` を含む）へ最終検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施26分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- Bedrock 追加検査: 禁止宣言コメントのみ。Rust 追加検査: `TransportWorld::spawn`（純粋データの登録API）、アダプタのテスト用ヘルパー `spawn_train`、禁止宣言コメントのみ（セッション22-Rust で追加された roadnav / station / 退避・譲りコードを含む現行ツリーで確認）。
- 検査3（Java 全ソースの "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、`WorldRenderEvents.AFTER_ENTITIES`（描画イベント名）、禁止宣言コメント、初期化ログ（entity-free transport）、駅名看板用 `SignBlockEntity`（バニラ看板の文字保持用、既出）のみ。セッション21〜22の新規コードにもエンティティ生成・登録パターンは含まれていない。
- 実行時の裏付け: セッション23の専用サーバー回帰でも初期化ログ「entity-free transport」と定義10件のロードを確認し、スポーンは一貫して「data object (no entity created)」であることはセッション19〜割り込みの各検証で確認済み。

**再実施26（最終回）の結果も実コード一致 0 件。監査は初回から最終回まで全26回すべて実コード一致 0 件で終了。**

## 再実施27（不具合修正セッション: セッション21の既知の不具合2件の修正、2026-11-19）

最終報告後のフォローアップとして実施した不具合修正（Java `InfraManager` の障害スパン／発車ブロッカー判定の路線文脈化、`VehicleManager.disembark` の降車時スロットル解除＋切断時クリーンアップ、Bedrock `main.js` の降車時駆動停止 `stopDriveUnit` と `playerLeave` 対応、Bedrock ロジックテストの拡張）を含む全ソース（Java/Rust/Bedrock/共通）と検証ドライバ（`java/client-test/*.sh`・`*.py`、`java/server-test/*.py`、本セッションの `drive-fix2.sh` を含む）へ再検査。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施27分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- Bedrock 追加検査: 禁止宣言コメントのみ（本セッションで追加した `stopDriveUnit` / `playerLeave` ハンドラにもエンティティ生成パターンは無い）。
- Rust 追加検査: `TransportWorld::spawn`（純粋データの登録API）、アダプタのテスト用ヘルパー `spawn_train`、禁止宣言コメントのみ（本セッションでは Rust コード無変更）。
- 検査3（Java 全ソースの "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人。今回の修正で増えた `VehicleManager.disembark` の引数型・切断ハンドラ経由の参照を含む）、`getEntityPos()`（座標アクセサ）、`WorldRenderEvents` 系の描画側コメント、禁止宣言コメント、初期化ログ（entity-free transport）、駅名看板用 `SignBlockEntity`（バニラ看板の文字保持用、既出）のみ。今回の修正コードにもエンティティ生成・登録パターンは含まれていない。
- 実行時の裏付け: 本セッションのワールド内検証でもスポーン時に「Spawned ut:maglev_shinkansen as data object … (no entity created)」が表示された（2回）。

**再実施27の結果も実コード一致 0 件（全27回すべて 0 件）。**

## 再実施28（改善セッション・サウンド担当: 車両サウンドの実装、2026-11-19）

サウンド実装（Java `dev.ut.sound.UtSounds` の新規追加、クライアント側 `dev.ut.client.sound` パッケージの新規追加、初期化クラスへの登録呼び出し各1行、sounds.json と生成 .ogg 9点の追加）を含むツリー状態で再検査。並行実施中の別セッション（項目1〜7等）の作業中ファイルもツリーに含まれた状態で検査した。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施28分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- Bedrock 追加検査: 禁止宣言コメントのみ。Rust 追加検査: `TransportWorld::spawn`（純粋データの登録API）、アダプタのテスト用ヘルパー `spawn_train`、禁止宣言コメントのみ（本セッションでは Rust/Bedrock コード無変更）。
- 検査3（Java 全ソースの "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人）、`getEntityPos()`（座標アクセサ）、`SignBlockEntity` / `SignText`（バニラ看板の文字保持用、既出）、描画イベント名、禁止宣言コメント、初期化ログ（entity-free transport）のみ。本セッションの新規サウンドコードの一致は `UtSounds` / `VehicleEngineSound` の Javadoc 内の禁止宣言コメント（「no entity is involved」等）のみで、サウンド再生は同期済みデータオブジェクトを読むだけでエンティティを生成・参照しない。
- 実行時の裏付け: 本セッションの専用サーバー回帰で初期化ログ「[UT] Sound events registered」と定義10件のロード、正常停止を確認。

**再実施28の結果も実コード一致 0 件（全28回すべて 0 件）。**

## 再実施29（改善セッション・ルート計算担当: 項目9〜12・15・17・18ステアリング、2026-11-19）

経路計画の全面改訂（Java `RoadDriveManager` の事前計算・障害物織り込み・到達可否チェック・迂回再計画、`DestinationListPayload` のルートポリライン拡張、クライアント `DestinationMapScreen` のルート線表示、`UtCommands.driveMenu` の最小変更）を含むツリー状態で再検査。並行実施中の別セッション（項目1〜7・サウンド）の作業中ファイルも含む。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施29分を追記）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。唯一の一致は従来どおり Bedrock `main.js` の禁止宣言コメントのみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- Bedrock 追加検査: 禁止宣言コメントのみ。Rust 追加検査: `TransportWorld::spawn`（純粋データの登録API）、アダプタのテスト用ヘルパー `spawn_train`、禁止宣言コメントのみ（本セッションでは Rust/Bedrock コード無変更）。
- 検査3（Java 全ソースの "entity" 出現）: `ServerPlayerEntity`（プレイヤー本人。本セッションの `RoadDriveManager` では通知先プレイヤーの取得と引数型のみ）、`getEntityPos()`（座標アクセサ）、`WorldRenderEvents` 系、禁止宣言コメント、初期化ログ（entity-free transport）、駅名看板用 `SignBlockEntity`（既出）のみ。本セッションの新規コード（経路計算・構造物ロケート・マップ表示）はブロック状態とチャンクの読み取りのみで、エンティティ生成・登録パターンは含まれていない。構造物ロケートはバニラの構造物配置データの検索であり、エンティティを生成しない。
- 実行時の裏付け: 本セッションの専用サーバー回帰で初期化・定義10件・正常停止を確認。

**再実施29の結果も実コード一致 0 件（全29回すべて 0 件）。**

## 再実施30（改善セッション・本隊: 項目1〜7・13・14・16・18、2026-11-19）

本隊の改善（Java: 状態リセットによるワールド間リーク修正、右クリック乗車用 `VehicleActionPayload` の新設、同期エントリへの自動運転/乗車者情報の追加、立つ/座る（車内歩行）の状態管理、座りポーズ用・ライダー平滑化用のクライアント mixin 2点、描画補間、飛行機/フェリーへのドア追加、クリエイティブタブ登録、ステアリング符号修正）を含むツリー状態で再検査。並行実施中の別セッション（サウンド担当・ルート計算担当）の作業中ファイルもツリーに含まれた状態で検査した。生出力は `reports/ENTITY-AUDIT-raw.txt`（再実施30分を追記。検査3は本セッションの新規/変更ファイルを対象に実施）。

- 検査1（生成・登録パターン）: **実コード一致 0 件**。一致は従来どおり Bedrock `main.js` の禁止宣言コメントと、Rust `TransportWorld::spawn`（純粋データの登録API、テスト含む）のみ。
- 検査2（Bedrock エンティティ定義ファイル）: 0 件。
- 検査3（Java の新規/変更ファイルの "entity" 出現）: プレイヤー描画まわりの型名・import（`PlayerEntityRenderer`、`PlayerEntityRenderState`、`AbstractClientPlayerEntity`、`ClientPlayerEntity`、`PlayerEntity`）と Javadoc 内の説明文（「no entity is involved」等）のみ。座りポーズ mixin はバニラの描画状態フラグ `hasVehicle` を立てるだけで、エンティティの生成・登録・スポーンは一切行わない。本検査の grep 時点では mixin の注入記述子は中間状態（後に `PlayerLikeEntity` へ修正済み。再実施29の生出力に最終形が記録されている）。
- 実行時の裏付け: 本セッションの専用サーバー回帰（最終JAR）で初期化・定義10件ロード・正常停止を確認。ワールド内検証でも車両は従来どおりデータオブジェクトとしてのみ存在し、スポーンされたエンティティは確認されていない。

**再実施30の結果も実コード一致 0 件（全30回すべて 0 件）。**
