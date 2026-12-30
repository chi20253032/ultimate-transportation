# Session 4 — Team C: 車内チェスト（車両収納）

## 結論

全車両に27スロット（チェスト1個分）の専用収納を追加した。収納は車両UUIDに紐づく
**データ（ItemStackのリスト）**として自前の PersistentState に保存され、サーバー
再起動後も残り、車両と一緒に移動する。ブロックエンティティもエンティティも
一切作らない（絶対ルール遵守）。開く操作はサーバー権威の GenericContainer
ScreenHandler 経由なので、アイテム移動はサーバー側で確定し複製は起きない。

## 設計

- **保存**: `VehicleChestStore`（静的ストア、MessageStore と同パターン）が
  車両UUID → 27スロットの `DefaultedList<ItemStack>` を保持。
  `VehicleChestPersistentState`（KEY: `ultimate_transportation_vehicle_chests`）が
  overworld の PersistentState に NBT 保存する。
  - ItemStack の直列化にはレジストリが必要で、PersistentState の Codec 実行時には
    参照できない。そのため復元直後は生NBTのまま保持し（PENDING）、
    `bind(server)` で得た `RegistryWrapper.WrapperLookup` を使って初回アクセス時に
    `Inventories.readNbt` で実体化する遅延方式にした。未開封エントリは生NBTのまま
    往復保存される。
- **開く条件（サーバー検証、搭乗のロック規則と同一）**:
  1. 車両が存在すること
  2. プレイヤーがその車両に乗っている（全座席・着席/起立どちらも可、
     `VehicleManager.isAboard`）か、車両中心から `車体長/2 + 8m` 以内に立っていること
  3. 道路車両が施錠中なら、その車両に紐づくキーを所持していること
     （`UtBlocks.hasKey`、board() と全く同じ条件式）
  拒否時は理由をアクションバーに表示する。
- **開いている間の再検証**: `VehicleChestInventory.canPlayerUse` が同じ検証を
  毎回行うため、車両が走り去る／削除される／施錠条件を満たさなくなると
  サーバーが画面を閉じる。開いたまま歩き去って使い続けることはできない。
- **画面**: バニラの `GenericContainerScreenHandler`（GENERIC_9X3、3行）+
  `SimpleNamedScreenHandlerFactory`。クライアント画面はバニラの
  GenericContainerScreen が自動で使われるため、専用画面コードは不要。
  タイトルは「車両収納（定義ID）」。OreUI のコンテナ系ミックスインとも素通りで共存する想定。
- **キー**: **C**（バニラ未割当・本Mod未使用を確認済み。既存: G/O/K/R/X/V/B/H/U/N、
  F7/F8）。クライアントは「乗っている車両 → なければ到達範囲内の最寄り車両」を
  ヒントとして送るだけて、権威は常にサーバー側。
- **車両削除時の扱い（選択肢のうち「その場に落とす」を採用）**:
  VehicleManager は編集禁止のため、削除フックではなく **1秒間隔の照合**で検出する。
  `VehicleChestService.tick` が収納のある全車両の最終位置を記録し続け、
  マネージャから消えた車両については、最後に確認した位置の真上（overworld）に
  `ItemScatterer.spawn` で中身を落としてからエントリを消す。
  これは「壊れたチェストが中身をこぼす」のと同じバニラのアイテムドロップ挙動であり、
  車両エンティティではない。ドロップ時に開いていた画面のリストは空にするため複製しない。
  どの削除経路（/ut remove、/ut admin、その他）でも同じく効く。

## 新規ファイル（全て dev.ut.storage パッケージ）

| ファイル | 役割 |
|---|---|
| `java/src/main/java/dev/ut/storage/VehicleChestStore.java` | 収納データの保持・遅延実体化・NBT読み書き・削除時ドロップ |
| `java/src/main/java/dev/ut/storage/VehicleChestPersistentState.java` | PersistentState シェル（MessagePersistentState と同型） |
| `java/src/main/java/dev/ut/storage/VehicleChestInventory.java` | ScreenHandler 用 Inventory 実装（canPlayerUse で再検証） |
| `java/src/main/java/dev/ut/storage/VehicleChestService.java` | 登録・開く処理と検証・削除照合 tick |
| `java/src/main/java/dev/ut/storage/OpenVehicleChestPayload.java` | C2S ペイロード `ultimate_transportation:vehicle_chest_open`（車両UUID文字列） |

## 共有ファイルへの append-only 追加（全て `// session4-chest` マーク付き）

### `java/src/main/java/dev/ut/UltimateTransportation.java`
1. import 2行（VehicleChestService / VehicleChestStore）
2. `onInitialize`: NaviRequest 受信登録の直後に `VehicleChestService.register();`
3. SERVER_STARTED: `MessageStore.bind(server);` の直後に `VehicleChestStore.bind(server);`
4. SERVER_STOPPED: `MessageStore.clear();` の直後に `VehicleChestStore.clear(); VehicleChestService.clear();`
5. END_SERVER_TICK: `PhoneService.tickWatchers(server);` の直後に `VehicleChestService.tick(server);`

### `java/src/client/java/dev/ut/client/UltimateTransportationClient.java`
1. import 1行（OpenVehicleChestPayload）
2. フィールド `private static KeyBinding chestKey;`
3. unstickKey 登録の直後に chestKey（Cキー）登録＋専用の END_CLIENT_TICK ハンドラ登録
   （既存の運転入力ハンドラには一切触れていない）

### 言語ファイル（キー追加のみ）
- `lang/en_us.json` / `lang/ja_jp.json`: `"key.ultimate_transportation.chest"` を末尾に追加
  （"Open vehicle storage" / "車両の収納を開く"）。JSON妥当性は検証済み。

編集禁止ファイル（VehicleManager.java、RoadDriveManager.java、PhoneActionPayload.java 等）
には一切触れていない。

## スマホ側エントリポイント（Team P への依頼仕様）

PhoneActionPayload は編集禁止のため、以下を Team P / 統合者に依頼する（実装は数行）:

1. **PhoneService.handleAction** にアクション分岐を1つ追加:
   - action 文字列: `"open_chest"`、vehicleUuid = 対象車両のUUID文字列、text = ""
   - 処理: `VehicleChestService.open(player, payload.vehicleUuid())`
     （検証は全て chest 側にあるので、PhoneService 側の追加検証は不要。
      ただしスマホの車両タブは「キーを所持する車両」だけを列挙する既存仕様なので、
      施錠車両はそもそも他人の画面に出ない想定）
2. **クライアント（PhoneScreen 車両タブ / WebPhoneScreen 車両タブ）**: 車両行に
   「収納」ボタンを追加し、押下で
   `new PhoneActionPayload("open_chest", vehicleUuid, "")` を送信。
   画面が閉じてコンテナ画面が開くのはサーバー側 openHandledScreen の挙動で自動。
3. なお距離検証があるため、遠方の車両をスマホから召喚中などの場合は
   「車両が遠すぎて収納を開けません。」と返るのが正しい挙動（乗車中 or 近接時のみ開ける）。

## 未検証・注意点（正直な申告）

- **コンパイル未検証**: 並行ビルド禁止ルールのため manual-build は実行していない。
  ビルド用ワークスペース（/tmp/utbuild）が残っておらず単独 javac チェックもできなかった。
  使用した API は全て本コードベース内の既存利用（MessageStore/MessagePersistentState の
  型、Inventories、GenericContainerScreenHandler 等）と照合済みだが、最終確認は
  統合者のソロビルド待ち。
- **実機未検証**: Cキーで開く、アイテムの出し入れ、再起動後の保持、施錠車両の拒否、
  削除時ドロップはすべてコードレベルの実装のみで、クライアント実機確認はしていない。
- 既知の仕様上の割り切り:
  - 収納エントリは「一度でも開いた車両」にだけ作られる（未開封車両は空なので問題なし）。
  - 削除ドロップは最大1秒遅れる（照合間隔）。LAST_POS は実行時のみ保持のため、
    万一「収納エントリだけ残って車両が存在しない」状態で起動した場合は位置不明で
    ドロップできずエントリを破棄する（通常の削除は全て稼働中に起き、その場で
    ドロップされるため、この経路は実質到達不能のはず）。
  - 複数人が同じ車両の収納を同時に開ける（バニラのチェストと同じ挙動。リストは共有で複製なし）。
