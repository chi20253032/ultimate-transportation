# ULTIMATE TRANSPORTATION — 設計書 (PHASE 2)

## 0. 絶対原則

**エンティティ完全不使用。** 車両は「エンティティ」ではなく、3環境共通の純粋データオブジェクト `Vehicle` として存在する。描画・衝突・乗車はすべて環境側アダプタがデータから導出する。コード検査: `reports/ENTITY-AUDIT.md`（grep 検査結果）。

## 1. 共通仕様（common/ に実データあり）

### 1.1 車両定義 (common/vehicle-definitions.json)

| フィールド | 意味 |
|---|---|
| id | 車種ID（例: `ut:commuter_train_front`） |
| category | rail / road / air / water |
| maxSpeed | 最高速度 (m/s) |
| acceleration | 加速度 (m/s^2) |
| brakeDeceleration | 制動減速度 (m/s^2) |
| length / width / height | 寸法 (m) |
| seats | 座席定義（運転席+客席、各 seat は車両ローカルオフセット） |
| couplable | 連結可否（鉄道のみ true） |
| powerType | electric / diesel / battery |
| modelParts | パーツ構成（body/wheels/doors/lights/pantograph 等、アニメーション単位） |

### 1.2 車両状態 (全環境共通の論理モデル)

```
VehicleState {
  uuid, definitionId,
  position: {x,y,z} (f64), yaw (deg), pitch (deg, 航空のみ実質使用),
  speed (m/s), throttle (-1..1), brake (0..1),
  doorsOpen: bool, lightsOn: bool,
  consistId (編成ID, 鉄道), consistIndex (編成内順序),
  routeId, energy (0..1 電力/燃料残量),
  riders: [playerId -> seatIndex]
}
```

### 1.3 路線・駅データ (common/routes-example.json)

`Route { id, name, category, stops: [{name, position}], path: [waypoint...] }`。鉄道は path に沿って追従、道路は自由走行+経路案内、航空・水上は waypoint 追従。

### 1.4 操作仕様

- 入力: 発進/停止、加速、減速、ドア開閉、ライト切替（PC: キー / ゲームパッド・タッチ: GUIボタン）。
- GUI 表示: 現在速度・最高速度・位置・進行方向・次停車駅・車両状態・電力/燃料・路線名。

## 2. 環境別実装方式

### 2.1 Java (Fabric, java/)

- 対象: Minecraft 1.21.11 / Fabric Loader 0.19.x / Fabric API / Java 21（理由は RESEARCH.md）。
- 車両管理: `VehicleManager`（サーバー権威）。永続化は `VehiclePersistentState`（NBT）。
- 描画: クライアント `WorldRenderEvents.AFTER_ENTITIES` で `VehicleRenderer` がモデルパーツを行列変換して直接描画。**エンティティ・EntityRenderer・ディスプレイ類は一切使わない。** 距離LOD（近: 全パーツ / 遠: ボディのみ）、視錐台外は描画省略。
- 同期: `VehicleSyncPayload`（CustomPayload、全量スナップショット+生成/削除）をサーバー→クライアント。操作入力は `VehicleInputPayload`（C2S）。
- 乗車: サーバーが毎tick、乗車中プレイヤーの位置を座席ワールド座標へテレポート追従させる独自方式（バニラの乗車エンティティ機構は使わない）。
- 列車連結: 編成は先頭車の軌跡（パス履歴）を後続車が車間距離ぶん遅れて追従する「トレイル追従」方式。分岐は軌跡がそのまま経路になるため自然に処理できる。
- GUI: `VehicleControlScreen`（速度・路線・状態表示 + 操作ボタン）。

### 2.2 Bedrock (bedrock/)

- 構成: ビヘイビアーパック（Script API）+ リソースパック（ブロックテクスチャ流用のみ）。
- 車両状態: ワールド Dynamic Properties に JSON 文字列で分割保存（32,767文字制限対応）。
- 描画: **ブロック配置ベース**。車両形状は定義済みブロックパターンで、移動時に旧セルを空気にし新セルへ再配置。回転は 4 方向（90°単位）のパターン切替。滑らかな移動は公式API上不可能（制限として明記）。
- 操作: `@minecraft/server-ui` の ActionForm で GUI（発進/加速/減速/停止/ドア/ライト）。チャット/アイテム使用イベントからも起動。
- Realms: server-admin / server-net 不使用、安定APIのみ、ウォッチドッグ配慮として 1tick の処理車両数を制限。**Realms 実機検証は未実施（未検証と明記）。**

### 2.3 Horizon (horizon/)

- `ut-core`（Horizon非依存 Rust クレート）: 車両物理（加速/制動/抵抗）、連結トレイル追従、路線グラフと最短経路、衝突用AABB、セーブ用シリアライズ。単体テスト付き。
- `ut-render`（描画抽象化）: パーツ単位メッシュ記述 + LOD 選択ロジック（プラットフォーム非依存）。
- `ut-horizon-adapter`: `mod_api` の Host/フック形状を模した trait 越しに、tick フックでコアを進め、描画フックへインスタンシング描画要求を渡す雛形。`horizon-mod.toml` 同梱。mod_api が変更中のため、アダプタ差し替えで追随する設計。**Horizon 実機での動作は未検証。**

## 3. パフォーマンス方針

- シミュレーションと描画の分離（コアは固定 20Hz、描画は補間）。
- 遠距離車両は更新頻度を落とす（Java/Horizon）。Bedrock は同時移動車両数を制限。
- 同期は差分優先、生成/削除時のみ全量。
- LOD: 距離で パーツ削減 → ボディのみ → 描画省略 の3段。

## 4. 未実装・制限（正直な記録）

- 航空・水上の本格飛行/航行シミュレーションは基盤（waypoint追従）のみ。Java版は鉄道・道路を優先実装。
- Bedrock の滑らかな移動・回転、車両内部描画は公式APIの制約で不可。
- 信号・発車案内板などのインフラ連動はデータ形式と最小実装（駅データ・案内表示）まで。
- サウンドは定義のみ（実音源なし）。
