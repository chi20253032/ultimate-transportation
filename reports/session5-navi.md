# 改善セッション5 Team N2（カーナビ レイアウトバグ監査・修正）報告

監査対象: バニラ `NaviScreen`、Web/facet ページ（`navi-facet.tsx` + `navi-facet.html`）、
旧JSページ `navi.html`、データ側 `NaviService` / `NaviDataPayload` / `NaviClientStore`。
ユーザーから個別バグの指定がなかったため、全画面を監査して実在する欠陥だけを直した。

## 見つけて直したバグ

### バニラ NaviScreen（java/src/client/java/dev/ut/client/screen/NaviScreen.java）

- **V1（重大）画面幅 < 564px でレイアウトが画面外にはみ出す**
  症状: 列配置が `cx±282` 固定で、854×480 ウィンドウ＋GUIスケール2（= 427×240）では
  左テキストが x=-69（画面外）から始まり、右の目的地列が x=495（画面幅427超）まで伸びていた。
  根本原因: 画面幅 ≥564px を暗黙に仮定した固定オフセット。
  修正: 列幅を実画面から導出（contentW = min(564, width-8)、rightX / leftW を算出）。
  検索欄・☆/出発ボタンの座標も rightX() 基準に変更。427px 幅では右列が 233..423 に収まる。

- **V2 左情報行が無制限に伸びて右列に被る**
  症状: 「目的地: <長い名前>」「次の案内: …」やサーバーメッセージ行が幅トリムなしで描画され、
  長いラベルでは検索欄・目的地リストの下に潜り込んだ。
  修正: 全行を `trim(…, leftW())`（省略記号付き）で描画。

- **V3 目的地行の詳細が生メートル表示＋無トリムで右端を突き抜ける**
  症状: `約123456m` のような表示（ページ内の他箇所は km 換算済みなのに此処だけ生値）、
  到達不可理由＋お気に入り等の連結で 190px を超えて画面外へ。
  修正: `formatDist(d.distanceM())` を使用し、詳細文字列全体を RIGHT_W でトリム。

- **V4 「出発: <名前>」ボタンラベルがボタンからはみ出す**
  症状: ButtonWidget はラベルを切り取らないため、長い目的地名がボタンの両側に溢れた。
  修正: ラベルをボタン内幅（RIGHT_W-24-8）にトリム。

- **V5 地図の上端が情報行と重なる**
  症状: 地図 y0=132 固定。情報行が最大8行あると最終行（y=131、行高約10px）が地図の上枠に重なった。
  また地図サイズがテキスト量を考慮していなかった。
  修正: 地図開始 y を「テキスト最終行の下 +6」に動的化し、サイズを
  min(170, 左列幅, 下部ボタン行までの残り) で制限。drawRouteMap の引数化。

- **V6 ETA が総分を無制限表示（例: 約2083分）**
  修正: 60分以上は「約H時間M分」形式に（Web 側 fmtEta も同一規則に統一）。

### Web / facet ページ

- **W1 地図 canvas が devicePixelRatio を無視してぼやける**
  症状: バッキングストアを CSS ピクセルで確保していたため、DPR>1（OS の拡大縮小が普通の
  実機環境）では地図全体が拡大表示でぼやけた。
  修正: `navi-facet.tsx` の drawMap と `navi.html` の drawMap 両方で、
  バッキングストアをデバイスピクセル（上限2倍）にし、ctx.setTransform で CSS 座標描画に統一。

- **W2 facet 版だけリサイズ再描画がない（旧JS版からの退行）**
  症状: navi.html には window resize リスナがあるのに facet 版には無く、リサイズ後は
  canvas のバッキングストアが旧サイズのまま CSS で引き伸ばされ、地図が歪んだ。
  停車中はサーバープッシュが来ないため恒常的に歪んだままだった。
  修正: NaviMap に ResizeObserver（サイズが実際に変わった時だけ再描画するガード付き。
  無ガード版は jsdom の smoke test でタイミング系チェックを壊したため、この形に確定）を追加。
  RO が無い環境では window resize にフォールバック。

- **W3 目的地詳細が生メートル表示（TSX / navi.html 両方）**
  修正: 両方とも fmtDist(e.distanceM) に統一（V3 と同種）。

- **W4 短い画面で左列下部のボタンに到達できない**
  症状: `.navi-grid { height: 100% }` がスクロールする main の中で固定され、バナー表示時は
  その分だけ溢れ、左列（約360px分の内容）がグリッドからはみ出してもスクロールで届かなかった。
  修正（navi-facet.html / navi.html 両方の style）: main を column flex 化し、
  グリッドを `flex: 1 0 auto; min-height: 368px` に変更。余裕があれば伸び、無ければ main がスクロールする。

- **W5 狭幅（縦長）で右列が潰れる**
  症状: 左列 300px 固定のため、ビューポート幅 640px 以下では目的地列が数十px 幅になった。
  修正: `@media (max-width: 640px)` で縦積みレイアウト（左列は幅自動、地図は高さ180px固定、
  リストは最大220px）に切替。

- **W6 目的地リストだけ高さ150px固定で、地図と伸縮バランスが悪い**
  修正: リスト側を flex 化（.dest-wrap 追加、.dest-scroll は flex:1 / min-height:48px）。
  TSX の DestList ルートに className="dest-wrap" を付与、navi.html のラッパ div にも同クラス。

## 監査して問題なしと確認した領域

- バニラ: 行インデックスの整合性（検索フィルタ・お気に入り切替後も viewIndices は
  ペイロード側インデックスを保持し、sendIndexed が正しく解決する）。tick の signature 比較は
  ラベル/到達可否/お気に入り/最近を含み、ボタンのラベル・有効状態が追随する。
  目的地ゼロ件時の空状態表示、p==null の待機表示、stale 警告の配置（情報行の1行として表示）。
- データ側: remainingM / nextTurnM / thenTurnM は距離の累積和で常に 0 以上。etaSec は
  実効速度に下限 0.8 m/s があるため有限。NaN・負値が表示文字列化する経路は見つからなかった。
  目的地 distanceM は 3D 距離の丸めで常に 0 以上（表示側の km 化は V3/W3 で対応）。
- Web: 行タイトル/詳細の省略（ut.css の .row .title/.detail が nowrap+ellipsis、.grow に
  min-width:0）、検索欄とリストの重なりなし、地図トグルは canvas 上の絶対配置で
  クリック対象との競合なし（canvas 自体はクリック未使用）、フィルタ後も元のインデックスで
  go/fav を送る実装（TSX / navi.html 両方）、到着/終了/リルート/ステールの各バナー配置。

## 変更ファイル

- java/src/client/java/dev/ut/client/screen/NaviScreen.java（V1〜V6、コメント `session5-navi`）
- webui-facet/src/navi-facet.tsx（W1, W2, W3, W6, fmtEta）
- java/src/main/resources/assets/ultimate_transportation/html/navi-facet.html（W4〜W6 の CSS）
- java/src/main/resources/assets/ultimate_transportation/html/navi.html（W1, W3〜W6、fmtEta）
- java/src/main/resources/assets/ultimate_transportation/html/navi-facet.js（esbuild 再バンドル、346,724 バイト）
- webui-facet/smoke-test.mjs（session5 の確認項目を4件追加）

共有ファイルの変更なし。mixin 追加なし。manual-build / サーバーテストは未実行（統合者の担当）。

## 検証結果

- 全ツリー javac（/tmp/utbuild が VM 再起動で消えていたため、残存していた
  ~/workspace/utbuild-route のクラスパスで代替）: エラー 0 件。
- jsdom smoke test: 37 項目 ALL PASS を 2 回連続で確認
  （従来 33 項目 + 新規: 距離の km 表示、ETA の時間表示、dest-wrap クラス、
  リサイズ後もページが更新され続けること）。
  なお ResizeObserver 無ガード版では既存の stale 警告チェックが失敗したため切り分けを行い、
  サイズ変化時のみ再描画するガード付き実装で全項目合格に至った（経緯は W2 参照）。
- navi.html インライン JS: node --check で構文 OK。

## 未検証（正直リスト）

- 実機 CEF / バニラ画面での見た目の最終確認はしていない（ヘッドレス検証のみ）。
  特に V1 の 427×240 での実描画と、W4/W5 の CSS レイアウトはブラウザ実レンダリング未確認。
- DPR の効きは jsdom では canvas が無いため未検証（コードは標準的な setTransform 方式）。
