#!/usr/bin/env python3
"""
Lingxi Vision Pack Exporter & ADB Pusher
Converts pretrained YOLO weights (YOLO-World / YOLOv8 / YOLOv11 / YOLOv10 / custom .pt)
into a plug-and-play Lingxi vision pack (model.onnx + pack.json) and optionally pushes it
directly to MIX 2S: /sdcard/Android/data/cn.lingxi.companion/files/vision-packs/<id>/

Examples:
  1) Export a custom 50-class desk-companion YOLO-World pack and push to MIX 2S:
     python tools/export_vision_pack.py --preset desk-world --out ./vision-packs/desk-world --push --serial YOUR_DEVICE_SERIAL

  2) Convert any GitHub pretrained YOLOv8 / OpenImages / HaGRID .pt weight:
     python tools/export_vision_pack.py --pt path/to/yolov8n-oiv7.pt --id oiv7-600 --name "OpenImages 600类" --format yolov8 --imgsz 416 --out ./vision-packs/oiv7-600 --push --serial YOUR_DEVICE_SERIAL

  3) Convert a YOLOv10 end-to-end weight (NMS-free):
     python tools/export_vision_pack.py --pt path/to/hagrid_yolov10n.pt --id hagrid-gesture --name "HaGRID 手势" --format yolov10 --imgsz 320 --out ./vision-packs/hagrid-gesture --push --serial YOUR_DEVICE_SERIAL
"""

import argparse
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path

DEFAULT_ADB = "adb"
DEFAULT_SERIAL = os.environ.get("ANDROID_SERIAL", "").strip()
REMOTE_PACKS_ROOT = "/sdcard/Android/data/cn.lingxi.companion/files/vision-packs"

# Curated 48 high-frequency desk & daily companion objects for YOLO-World open-vocabulary freezing
DESK_WORLD_CLASSES = [
    ("person", "人"),
    ("cat", "猫咪"),
    ("dog", "小狗"),
    ("coffee cup", "咖啡杯"),
    ("milk tea cup", "奶茶杯"),
    ("water bottle", "水瓶"),
    ("mug", "马克杯"),
    ("thermometer cup", "保温杯"),
    ("smartphone", "手机"),
    ("laptop", "笔记本电脑"),
    ("tablet", "平板电脑"),
    ("computer monitor", "显示器"),
    ("keyboard", "键盘"),
    ("computer mouse", "鼠标"),
    ("mouse pad", "鼠标垫"),
    ("headphones", "头戴耳机"),
    ("earbuds case", "蓝牙耳机盒"),
    ("game controller", "游戏手柄"),
    ("handheld game console", "掌机"),
    ("power bank", "充电宝"),
    ("charger", "充电头"),
    ("usb cable", "数据线"),
    ("desk lamp", "台灯"),
    ("glasses", "眼镜"),
    ("watch", "手表"),
    ("pen", "笔"),
    ("notebook", "笔记本"),
    ("book", "书"),
    ("tissue box", "抽纸盒"),
    ("medicine bottle", "药瓶"),
    ("medicine box", "药盒"),
    ("anime figure", "手办"),
    ("plush toy", "毛绒玩偶"),
    ("cardboard box", "快递盒"),
    ("snack bag", "零食袋"),
    ("apple", "苹果"),
    ("banana", "香蕉"),
    ("orange", "橘子"),
    ("bowl", "碗"),
    ("chopsticks", "筷子"),
    ("spoon", "勺子"),
    ("scissors", "剪刀"),
    ("keys", "钥匙"),
    ("wallet", "钱包"),
    ("backpack", "背包"),
    ("potted plant", "小盆栽"),
    ("remote control", "遥控器"),
    ("speaker", "音箱"),
]


def export_pack(args):
    try:
        from ultralytics import YOLO
    except ImportError:
        print("ERROR: 需要先安装 ultralytics 与 onnx：pip install ultralytics onnx onnxslim", file=sys.stderr)
        sys.exit(1)

    out_dir = Path(args.out).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    if args.preset == "desk-world":
        weights = args.pt or "yolov8s-worldv2.pt"
        pack_id = args.id or "desk-world-48"
        pack_name = args.name or "桌搭精选48类 (YOLO-World)"
        fmt = "yolov8"
        labels_en = [en for en, _ in DESK_WORLD_CLASSES]
        labels_zh = [zh for _, zh in DESK_WORLD_CLASSES]
        print(f"[1/3] 加载 YOLO-World 权重: {weights} 并固化 {len(labels_en)} 个桌搭词表...")
        model = YOLO(weights)
        model.set_classes(labels_en)
    else:
        if not args.pt:
            print("ERROR: 请提供 --pt <权重路径> 或使用 --preset desk-world", file=sys.stderr)
            sys.exit(1)
        weights = args.pt
        pack_id = args.id or Path(weights).stem
        pack_name = args.name or pack_id
        fmt = args.format
        print(f"[1/3] 加载权重: {weights} (format={fmt})...")
        model = YOLO(weights)
        names_map = model.names
        if isinstance(names_map, dict):
            labels_en = [str(names_map[i]) for i in sorted(names_map.keys())]
        else:
            labels_en = [str(x) for x in names_map]
        labels_zh = list(labels_en)
        if args.zh_map and Path(args.zh_map).is_file():
            zh_dict = json.loads(Path(args.zh_map).read_text(encoding="utf-8"))
            labels_zh = [str(zh_dict.get(en, en)) for en in labels_en]

    print(f"[2/3] 导出静态 ONNX (imgsz={args.imgsz}, opset=17, simplify=True)...")
    exported = model.export(format="onnx", imgsz=args.imgsz, opset=17, simplify=True, dynamic=False)
    exported_path = Path(str(exported))
    target_onnx = out_dir / "model.onnx"
    shutil.copy2(exported_path, target_onnx)

    meta = {
        "id": pack_id,
        "name": pack_name,
        "format": fmt,
        "inputSize": int(args.imgsz),
        "inputName": args.input_name,
        "outputName": args.output_name or ("output" if fmt == "yolox" else "output0"),
        "rgb": fmt != "yolox",
        "normalize": fmt != "yolox",
        "conf": float(args.conf),
        "iou": float(args.iou),
        "maxDets": 300 if fmt == "yolov10" else 15,
        "labels": labels_en,
        "labelsZh": labels_zh,
    }
    target_json = out_dir / "pack.json"
    target_json.write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    size_mb = target_onnx.stat().st_size / (1024 * 1024)
    print(f"[3/3] 打包完成: {out_dir} (model.onnx = {size_mb:.1f} MB, {len(labels_en)} 类)")

    if args.push:
        adb = args.adb if os.path.isfile(args.adb) else "adb"
        remote_dir = f"{REMOTE_PACKS_ROOT}/{pack_id}"
        print(f"[ADB] 推送到 {args.serial}:{remote_dir} ...")
        subprocess.run([adb, "-s", args.serial, "shell", f"mkdir -p '{remote_dir}'"], check=True)
        subprocess.run([adb, "-s", args.serial, "push", str(target_onnx), f"{remote_dir}/model.onnx"], check=True)
        subprocess.run([adb, "-s", args.serial, "push", str(target_json), f"{remote_dir}/pack.json"], check=True)
        print("推送完成！在手机「识物」弹窗点一下「刷新」即可切换使用。")


def main():
    p = argparse.ArgumentParser(description="Export pretrained YOLO weights into Lingxi hot-swappable vision packs.")
    p.add_argument("--preset", choices=["desk-world"], default=None, help="一键预设：desk-world (48类桌搭精选 YOLO-World)")
    p.add_argument("--pt", default=None, help="源 PyTorch .pt 权重路径（如 yolov8s-worldv2.pt / yolov8n-oiv7.pt / hagrid.pt）")
    p.add_argument("--id", default=None, help="模型包唯一 ID（目录名）")
    p.add_argument("--name", default=None, help="手机界面显示名称")
    p.add_argument("--format", choices=["yolov8", "yolov10", "yolox"], default="yolov8", help="ONNX 输出格式")
    p.add_argument("--imgsz", type=int, default=416, help="输入尺寸（推荐 320/416/640；MIX 2S 推荐 416 提速 2 倍）")
    p.add_argument("--input-name", default="images", help="ONNX 输入节点名")
    p.add_argument("--output-name", default=None, help="ONNX 输出节点名（默认 yolov8/10 为 output0，yolox 为 output）")
    p.add_argument("--conf", type=float, default=0.26, help="置信度阈值")
    p.add_argument("--iou", type=float, default=0.45, help="NMS IoU 阈值")
    p.add_argument("--zh-map", default=None, help="可选中英文标签映射 JSON 文件")
    p.add_argument("--out", required=True, help="输出目录路径")
    p.add_argument("--push", action="store_true", help="导出后自动通过 ADB 推送到 MIX 2S")
    p.add_argument("--adb", default=DEFAULT_ADB, help="adb.exe 路径")
    p.add_argument("--serial", default=DEFAULT_SERIAL, help="目标设备序列号")
    args = p.parse_args()
    if args.push and not args.serial.strip():
        p.error("--push requires --serial or ANDROID_SERIAL")
    export_pack(args)


if __name__ == "__main__":
    main()
