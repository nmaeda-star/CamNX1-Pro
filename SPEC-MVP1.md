# CamNX1 Pro MVP1 仕様（Aider実装用）

全体設計は DESIGN.md を参照。本書はMVP1（撮影）の実装仕様と段階分け。
対象機: Bluefox NX1 背面カメラ（cameraId "0" 想定だが LENS_FACING_BACK で選ぶ）。
言語: Java 17、Camera2直接利用、外部ライブラリなし（AndroidX不使用）。
ビルド: `.\gradlew.bat assembleDebug`（EVO、JDK17、SDK35、AGP 8.6.1）。

## 実測済みの前提

- YUV_420_888 は 5184x3888 まで取得可。JPEGも同サイズ可。RAW不可。
- 露出時間 100000ns〜400000000ns、ISO 100〜2400（アナログ上限240）。
- MANUAL_SENSOR / MANUAL_POST_PROCESSING あり。
- 画面 540x1168 縦。UIはプログラム生成（XMLレイアウト不使用でよい）。

## 段階

各段階で `.\gradlew.bat assembleDebug` を実行し、結果を報告すること。
1段階=1コミット。ファイルは基本 MainActivity.java 1本に収め、
肥大化したら段階5以降で分割を相談する。

### 段階1: プレビュー
- CAMERA権限リクエスト
- TextureView にプレビュー表示（4:3、横幅いっぱい、アスペクト維持）
- 背面カメラを開き、TEMPLATE_PREVIEW の repeating request
- 画面下部に状態テキスト（cameraId、プレビュー解像度、露出/ISOの結果値）
- onPause/onResume でカメラ開閉を正しく行う
受入: ビルド成功。実機でプレビューが映り、状態テキストに露出・ISOが出る。

### 段階2: 静止画撮影
- シャッターボタン
- ImageReader YUV_420_888 5184x3888 で撮影（セッションにプレビュー+Reader）
- YUV_420_888 → NV21 変換 → YuvImage で JPEG 化（品質95、回転90度補正）
- MediaStore (DCIM/NX1Camera) へ保存
- 撮影パラメータJSON（日時、露出、ISO、フォーカス距離、WBゲイン、
  neutralColorPoint）をアプリ外部ファイル領域へ同名で保存
- 撮影中はボタン無効化、完了でトースト+状態テキスト更新
受入: ビルド成功。実機で撮影でき、ギャラリーにJPEG、JSONが残る。

### 段階3: マニュアル露出
- AE / M トグル。M時は SS・ISO スライダー（対数スケール、1/3EV刻み表示）
  - SS: 1/10000〜0.4s。表示は 1/250、0.4" 形式
  - ISO: 100〜2400。240超は表示を黄色にする
- M時は CONTROL_AE_MODE_OFF + SENSOR_EXPOSURE_TIME / SENSITIVITY /
  FRAME_DURATION（max(露出, 33ms)）をプレビューと撮影の両方に適用
- AE時は EV補正スライダー（-2.0〜+2.0、0.5刻み、aeCompensationStep=1/2）
受入: ビルド成功。MでSS/ISOを変えるとプレビュー明るさと撮影結果が追従。

### 段階4: フォーカス
- タップAF/AE: プレビュータップ位置から MeteringRectangle を作り
  AF_TRIGGER_START。AEリージョンも同じ位置
- AF / MF トグル。MF時は距離スライダー（0〜10 diopter、0.01刻み）、
  CONTROL_AF_MODE_OFF + LENS_FOCUS_DISTANCE
- 結果の focusDistance を常時表示。AF合焦値をMF初期値に引き継ぐ
受入: ビルド成功。タップでピントが合い、MFで距離が変わる。

### 段階5: WBとISP素通し設定
- WBプリセット切替: AWB / 昼光 / 曇天 / 蛍光灯 / 白熱灯
  （CONTROL_AWB_MODE の対応値）
- 撮影リクエストに素通し設定:
  TONEMAP_MODE_CONTRAST_CURVE + リニアカーブ（17点）、
  NOISE_REDUCTION_MODE_OFF、EDGE_MODE_OFF、HOT_PIXEL_MODE_OFF
  ※プレビューには適用しない（見た目優先）。設定ON/OFFトグル付き
- ヒストグラム表示（プレビュー結果ではなく、撮影後YUVの輝度分布を
  状態テキスト横に簡易バー表示でも可。プレビューYUV解析はMVP3）
受入: ビルド成功。WB切替で色が変わり、素通しON/OFFで撮影JPEGが変わる。

## 共通ルール

- 例外は握り潰さず状態テキストに表示する
- カメラ用 HandlerThread を使う。UI更新は runOnUiThread
- 文字列は日本語UIでよい
- コミットメッセージは日本語で段階番号を含める

## テスト運用

- 純粋ロジック（画像処理座標変換パラメータ計算）を追加変更したら、
  対応するJUnitテストを `app/src/test` 配下に書くこと。
- 検証は `.\gradlew.bat testDebugUnitTest assembleDebug` を毎回実行し、
  両方成功してから次へ進むこと。
