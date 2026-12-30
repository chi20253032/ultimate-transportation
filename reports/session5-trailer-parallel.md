# セッション5 トレーラー最終カット — 第2撮影ライン（並行撮影）中間報告

状態: **ライン構築完了・クライアント起動はメモリ不足のため保留（第1ライン保護を優先）**
作成: 2026-11-22 18:2x JST

## 結論

第2ラインの撮影系は起動直前まで構築済み。しかし起動前メモリ確認で
**MemAvailable 約349〜440MB / SwapFree 約578〜591MB** しかなく、
Minecraft クライアント（第1ライン実績で RSS 約2.3GB）の追加起動は
OOM killer の誘発リスクが高い（最大 RSS の第1ラインクライアントが
最有力の kill 対象になる）。安全条件「第1ラインの進捗が最優先」に従い、
**クライアント起動を見送った**。Xvfb :108 のみ起動済み（RSS 19MB、無害）。

## 構築済みの構成

| 要素 | 第1ライン | 第2ライン（今回構築） |
|---|---|---|
| ディスプレイ | Xvfb :107 (1920x1080) | Xvfb :108 (1920x1080)、PID 11976、`cap5b/xvfb.pid` に記録 |
| ゲームディレクトリ | `java/client-test/run-trailer` | `java/client-test/run-trailer2`（独立コピー 289MB、ファイル一覧完全一致、logs/xdg は除去） |
| MOD | セッション5最終JAR | 同一（コピー内 JAR の MD5 = `594dd9227340abd4fcf8efe46c83f879` を確認済み）＋ Fabric API のみ |
| 作業ディレクトリ | `ut-trailer/cap5/` | `ut-trailer/cap5b/`（orch.py + TrailerDrive をコピーし、DISPLAY=:108 / クラスパス cap5b / LogSync のログパスを run-trailer2 に差し替え、構文検証済み） |
| 起動スクリプト | `start-trailer5-client.sh` | `start-trailer5b-client.sh`（DISPLAY=:108、gameDir=run-trailer2、-Xmx768M、username UTClient2、uuid 2222…、起動時に自 PID を `cap5b/client.pid` へ記録） |
| PID 管理 | — | 自ラインのプロセスは PID ファイル（xvfb.pid / client.pid）でのみ管理。pkill 等の広域パターンは不使用 |

## 起動手順（メモリに余裕が出たら、この順で即開始できる）

1. `grep MemAvailable /proc/meminfo` が概ね 2.5GB 以上あることを確認
2. `~/workspace/ut-trailer/start-trailer5b-client.sh` をバックグラウンド起動（PID は cap5b/client.pid）
3. タイトル→RouteTest（run-trailer2 のセーブ）を開き、`/ut list` で自ワールド内の車両座標を再確認
   （run-trailer2 のワールドはコピー時点のスナップショット。第1ライン側の進行とは独立）
4. `python3 ~/workspace/ut-trailer/cap5b/orch.py` を起動し、担当カットを後ろから撮影：
   seg12-end → seg11-night → seg10-navi → seg09-phone → seg08-board → seg07-water →
   seg06-air → seg05-taxi → seg03-maglev（未撮影分のみ）
5. 各カット開始前に `frames-final/<seg>/CLAIM2.txt` を置いて占有宣言。
   seg01-title / seg04-road（完了済み）と seg02-rail（第1ライン撮影中）には触らない

## 担当カット・フレーム数・撮影速度

- 撮影したカット: **なし**（クライアント未起動のため）
- 実測撮影速度: 未計測（第2ライン）。参考: 第1ラインは約6秒/フレーム（実測 5フレーム/30秒）
- なお CPU も共有 1.5 コアで第1ラインが使用中のため、仮に起動できても
  並行ゲインは限定的（両ラインとも描画が CPU 律速）という見通しも併記する

## 事故

なし。第1ラインへの影響なし（seg02-rail は本報告時点で 30 フレームまで進行、正常）。

## 判断の根拠（数値）

- 起動前: MemTotal 8,124,900 kB / MemAvailable 440,592 kB → 構築後 349,224 kB
- 第1ラインクライアント (KnotClient, -Xmx1G) の RSS: 約2,359,200 kB
- 第2ラインに必要な実メモリ見込み: 最低でも 1.5GB 級（タイトル到達時点でも 1GB 超が通例）
- 空き + スワップ空きの合計（約0.93GB）を下回るため、起動は見送りが妥当と判断
