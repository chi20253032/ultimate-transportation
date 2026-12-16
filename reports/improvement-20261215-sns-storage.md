# 改善項目3: SNSライブ反映＋再起動後永続化／車両収納（27スロット）再起動後永続化

実施日: 2026-12-15。担当範囲は SNS（`dev.ut.sns`）と車両収納（`dev.ut.storage`）のみ。
**結論: 両方とも現行実装で正しく動作した。コード修正は不要（変更ファイルなし）。**

## 検証方式

- 実専用サーバー（MC 1.21.11 / Fabric Loader 0.19.3 / Fabric API 0.141.2+1.21.11、
  `java/build/libs/ultimate-transportation-1.0.0.jar` md5 `4d70d2fdb13241510aa65f9e0f2a0d33`、
  KnotServer 直起動、flat ワールド、`online-mode=false`、隔離ディレクトリ・ポート 25571）。
  Gradle は使っていない（既知のとおり未検証のまま）。JAR は既存の手動ビルド成果物をそのまま使用し、
  本項目では再ビルドしていない（修正が無かったため）。
- プロトコルレベルの偽クライアント2台（ProbeA / ProbeB、Python、自作プローブ）。
  実クライアントの GUI は使っていない。SNS は `phone_action` ペイロード送信と
  `phone_data` ペイロード受信で、収納は `vehicle_chest_open` ペイロード＋
  バニラ `container_click` パケット（実クリック相当）で操作した。
- サーバーは合計4回起動（phase1 新規 → phase2/3/3b 再起動3回）。各回 `save-all` → `stop`、終了コード0。
- チェック総数 **24件、全件 PASS**（phase1: 14/14、phase2: 4/4、phase3: 3/3、phase3b: 3/3）。

## SNS ライブ反映（検証済み）

投稿前 0件 → 次の遷移をすべて「相手クライアントが操作なしで受信した `phone_data`」で確認:

| 操作 | 結果 |
|---|---|
| A が投稿 `ut3-post-one`（id=1） | B が即時受信（1件、likes=0、mine=false）。A 自身も mine=true で受信 |
| B がいいね | A が即時受信（likes=1、liked=false、mine=true）。B は liked=true |
| A が2件目投稿（5秒レート制限後、id=2） | B が即時受信（2件、新しい順、id=1 の likes=1・liked=true 維持） |
| B が A の投稿（id=2）を削除試行 | 拒否され2件のまま（再取得で確認） |
| A が自分の投稿（id=2）を削除 | B が即時受信して1件に戻る |

サーバー側経路: `SnsService.broadcastRefresh` が他プレイヤー全員へ `PhoneService.sendData`、
操作者本人は `PhoneService.handleAction` の末尾送信。クライアント側は開いている画面を
その場で更新する（Web版はフィードのみ再描画で入力欄保持、通常版はタブ保持で再構築）。
GUI 実画面での目視は未検証（下記）。

## SNS 再起動後永続化（検証済み）

- 停止前: 投稿1件（id=1、`ut3-post-one`）、いいね1件（ProbeB）。
- 保存ファイル `world/data/ultimate_transportation_sns.dat`（217 bytes）の中身を確認:
  `nextId=3`、投稿1件（author/authorName=ProbeA/text）、likes に ProbeB の UUID 1件。
- 再起動1回目（phase2）: A・B とも再取得で投稿1件・likes=1、B は liked=true、A は mine=true。
- 再起動2・3回目（phase3 / phase3b）でも同一（投稿1件、likes=1）。

## 車両収納（27スロット）再起動後永続化（検証済み）

- `ut:city_car` を1台スポーン（uuid `0103d5b6-f8b5-4b23-b7a7-27a14f0a935a`）。
  C キー相当の `vehicle_chest_open` で画面が開き（open_screen、menu=2）、
  コンテナ内容は63スロット（収納27＋プレイヤー36）で送られた。
- 実クリック（container_click）でダイヤモンド×7 をスロット0、エメラルド×3 をスロット26へ投入。
  サーバーからのスロット更新で両方確認（item raw id 898 / 899）。
- 保存ファイル `world/data/ultimate_transportation_vehicle_chests.dat`（171 bytes）を確認:
  車両 UUID 1件、`Items` 2件（`minecraft:diamond` count7 Slot0、`minecraft:emerald` count3 Slot26）。
- 再起動1回目（phase2）は**収納を開けずに**停止（未開封 PENDING のまま往復させるため）。
- 再起動2回目（phase3）で開封: スロット0=ダイヤ×7、スロット26=エメラルド×3、収納内の非空はちょうど2スロット。
- 再起動3回目（phase3b、開封済み LOADED 状態を経た後）でも同一内容を確認。

つまり「投入（dirty）→停止でエンコード→再起動→未開封のまま再停止→再起動→開封して復元→
再停止→再起動→再開封」まで往復が成立した。`SERVER_STOPPED` でのストアクリアが保存を
潰すことも無かった（保存が先に完了していることを実地で確認）。

## 設計確認（コード読解）

- 収納はブロックエンティティでもエンティティでもなく、車両 UUID キーの
  `DefaultedList<ItemStack>`（27）＋ overworld の `PersistentState`。
  SNS も同様に静的リスト＋ `PersistentState`。エンティティ生成パターンの grep は
  `dev.ut.sns` / `dev.ut.storage` とも **0件**。
- 変更操作はすべて `markDirty` 済み（SNS: post/like/delete、収納: setStack/removeStack/clear/dropAndForget）。
- 収納の復元は遅延実体化（PENDING の生 NBT → 初回アクセスで ItemStack 化）。
  未開封エントリは元の NBT のまま再保存される。

## 未検証（正直な残り）

- 実クライアント GUI（通常 UI / Web UI）での SNS フィード目視・収納画面の見た目。
  プロトコルレベルではペイロード往復まで確認済み。
- コンポーネント付きアイテム（名前付き・カスタムデータ等）の収納往復。
  今回は素のダイヤ/エメラルドのみ（車両キー自体はプレイヤー側にあり収納には入れていない）。
  コード上は `ItemStack.CODEC` 経由なので保持されるはずだが、実地未確認。
- 大量投稿（フィード表示上限50件超）・複数車両の収納同時・車両削除時のドロップ
  （`dropAndForget`）の実地確認は今回の範囲外（未実施）。
- Gradle ビルドは従来どおり未検証（本項目では再ビルド自体を行っていない）。

## 変更ファイル

なし（リポジトリ内のコード・ドキュメントとも無変更。本レポートのみ追加）。
検証用プローブ／ドライバ／隔離サーバーはリポジトリ外（`~/.ut3/`）に置いた。
他ワーカー担当ファイル（移動・自動運転・コックピット・タクシー）には触れていない。
なお検証中に `java/build/libs/ultimate-transportation-1.0.0.jar` は他ワーカーの
再ビルドで差し替わった形跡がある（md5 が途中で変化）。最終検証で使ったのは
上記 md5 `4d70d2fdb13241510aa65f9e0f2a0d33` の JAR で、現在の `build/libs` と一致する。
