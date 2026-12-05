#!/usr/bin/env python3
# Copyright (c) 2026 the BuildCraftUnofficial contributors
#
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
"""Export a BuildCraft engine compat model to a self-contained .glb for Blender.

Reads assets/buildcraftunofficial/compat_models/<variant>.json (following "parent"),
evaluates its coordinate expressions at a chosen piston stroke (the "progress_size" and
"trunk_tex" variables are mirrored in code and checked against the JSON) and writes one binary glTF with
the textures embedded and nearest-neighbour filtering, so pixels stay crisp.

Scale: 1 model pixel = 1/16 m, so one block is 1 m (Blockbench and Minecraft convention).
The engine stands centred on the origin, bottom at 0, output face UP, as in the JSON.

Scene objects:
  engine_rest      piston down (progress 0), the base for a new model
  engine_extended  piston at full stroke (progress 0.5), 1.5 m to the side, for clearance
  voxel_1px        a 1x1x1 pixel reference cube (1/16 m), magenta, beside the engine

Usage: python -I scripts/engine-model-to-gltf.py [--variant engine_stone] [--stage blue]
                                                 [--out build/blender/engine_stone.glb]
Blender: File > Import > glTF 2.0.

Not exported: the trunk's heat glow ("light"), so the trunk looks unlit in Blender.
"""
import argparse
import json
import re
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/buildcraftunofficial"
MODELS = ASSETS / "compat_models"
TEXTURES = ASSETS / "textures"

PX = 1.0 / 16.0
EXTENDED_OFFSET_X = 1.5  # metres between the two poses


def load_model(name, seen=()):
    if name in seen:
        sys.exit(f"parent cycle: {' -> '.join(seen + (name,))}")
    path = MODELS / f"{name}.json"
    if not path.is_file():
        sys.exit(f"no compat model {path}")
    data = json.loads(path.read_text(encoding="utf-8"))
    # The facing rotation rule is ignored on purpose: the export always faces UP, where the
    # rule is inert. Any other rule would change the geometry, so it stops the export.
    for rule in data.get("rules", []):
        if rule.get("type") != "builtin:rotate_facing" or rule.get("from") != "Facing.UP":
            sys.exit(f"{name}.json has a rule this script does not apply: {rule}")
    unknown = set(data) - {"textures", "parent", "shade", "variables", "rules", "elements"}
    if unknown:
        sys.exit(f"{name}.json uses unsupported keys {sorted(unknown)}")
    textures = {}
    elements = data.get("elements", [])
    variables = data.get("variables", {})
    parent = data.get("parent")
    if parent:
        p_tex, p_el, p_var = load_model(parent.split("/")[-1], seen + (name,))
        textures.update(p_tex)
        elements = p_el + elements  # the game draws the parent's elements, then the child's
        variables = {**p_var, **variables}
    textures.update(data.get("textures", {}))
    return textures, elements, variables


# The JSON variables this script mirrors in code. A change to either in engine_base.json
# stops the export rather than being silently ignored.
EXPECTED_VARIABLES = {
    "progress_size": "(progress > 0.5 ? ((1 - progress) * (8 * 2 - 0.01)) : (progress * (8 * 2 - 0.01)))",
    "trunk_tex": "'#trunk_' + stage",
}
SUPPORTED_ELEMENT_KEYS = {"name", "from", "to", "faces", "light"}
SUPPORTED_FACE_KEYS = {"uv", "texture"}


def check_variables(variables):
    for key, expected in EXPECTED_VARIABLES.items():
        if variables.get(key) != expected:
            sys.exit(f"engine_base.json variable {key!r} changed; update this script to match:\n"
                     f"  json:     {variables.get(key)!r}\n  mirrored: {expected!r}")


def progress_size(progress):
    # Mirrors engine_base.json's "progress_size" variable.
    stroke = 8 * 2 - 0.01
    return (1 - progress) * stroke if progress > 0.5 else progress * stroke


def eval_number(value, env):
    if isinstance(value, (int, float)):
        return float(value)
    expr = value
    for k, v in env.items():
        expr = re.sub(rf"\b{k}\b", repr(v), expr)
    if not re.fullmatch(r"[0-9.+\-*/() eE]+", expr):
        sys.exit(f"unsupported coordinate expression: {value!r}")
    return float(eval(expr, {"__builtins__": {}}))


def resolve_texture(value, textures, stage):
    ref = value.strip("'")
    if value == "trunk_tex":
        ref = f"#trunk_{stage}"
    seen = set()
    while ref.startswith("#"):
        if ref in seen or ref not in textures:
            sys.exit(f"unresolved texture {value.strip(chr(39))}")
        seen.add(ref)
        ref = textures[ref]
    if ref.startswith("_ABSTRACT_"):
        sys.exit(f"{value.strip(chr(39))} is abstract in engine_base; pick a concrete --variant")
    path = ref.partition(":")[2]
    return TEXTURES / f"{path}.png"


# Corner order per face as seen from outside: TL, TR, BR, BL.
def face_corners(face, a, b):
    x1, y1, z1 = a
    x2, y2, z2 = b
    return {
        "north": [(x2, y2, z1), (x1, y2, z1), (x1, y1, z1), (x2, y1, z1)],
        "south": [(x1, y2, z2), (x2, y2, z2), (x2, y1, z2), (x1, y1, z2)],
        "west": [(x1, y2, z1), (x1, y2, z2), (x1, y1, z2), (x1, y1, z1)],
        "east": [(x2, y2, z2), (x2, y2, z1), (x2, y1, z1), (x2, y1, z2)],
        "up": [(x1, y2, z1), (x2, y2, z1), (x2, y2, z2), (x1, y2, z2)],
        "down": [(x1, y1, z2), (x2, y1, z2), (x2, y1, z1), (x1, y1, z1)],
    }[face]


NORMALS = {"north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0),
           "east": (1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}


def box_faces(a, b, faces, offset):
    """Yield (face_name, positions[4], uvs[4], texture) for each face; coords in pixels."""
    for name, (uv, tex) in faces.items():
        u1, v1, u2, v2 = uv
        corners = face_corners(name, a, b)
        pos = [((x - 8) * PX + offset, y * PX, (z - 8) * PX) for x, y, z in corners]
        tl, tr, br, bl = (u1 / 16, v1 / 16), (u2 / 16, v1 / 16), (u2 / 16, v2 / 16), (u1 / 16, v2 / 16)
        # BuildCraft's compat baker (ModelUtil.createFace/getPoints) mirrors U on north and east
        # and V on up, relative to vanilla's unmirrored-from-outside mapping. Match the game.
        uvs = {"north": [tr, tl, bl, br], "east": [tr, tl, bl, br],
               "up": [bl, br, tr, tl]}.get(name, [tl, tr, br, bl])
        yield name, pos, uvs, tex


class GlbBuilder:
    def __init__(self):
        self.bin = bytearray()
        self.gltf = {"asset": {"version": "2.0", "generator": "BuildCraft engine-model-to-gltf"},
                     "scene": 0, "scenes": [{"nodes": []}], "nodes": [], "meshes": [],
                     "materials": [], "textures": [], "images": [], "accessors": [],
                     "bufferViews": [], "samplers": [{"magFilter": 9728, "minFilter": 9728,
                                                      "wrapS": 33071, "wrapT": 33071}]}
        self.materials = {}

    def _view(self, data, target=None):
        while len(self.bin) % 4:
            self.bin.append(0)
        view = {"buffer": 0, "byteOffset": len(self.bin), "byteLength": len(data)}
        if target:
            view["target"] = target
        self.bin.extend(data)
        self.gltf["bufferViews"].append(view)
        return len(self.gltf["bufferViews"]) - 1

    def _accessor(self, values, comp, kind, target, minmax=False):
        flat = [c for v in values for c in (v if isinstance(v, tuple) else (v,))]
        fmt = "f" if comp == 5126 else "I"
        acc = {"bufferView": self._view(struct.pack(f"<{len(flat)}{fmt}", *flat), target),
               "componentType": comp, "count": len(values), "type": kind}
        if minmax:
            acc["min"] = [min(v[i] for v in values) for i in range(3)]
            acc["max"] = [max(v[i] for v in values) for i in range(3)]
        self.gltf["accessors"].append(acc)
        return len(self.gltf["accessors"]) - 1

    def material(self, png):
        key = str(png) if png else "__voxel__"
        if key in self.materials:
            return self.materials[key]
        mat = {"name": png.stem if png else "voxel_reference", "doubleSided": False,
               "pbrMetallicRoughness": {"metallicFactor": 0.0, "roughnessFactor": 1.0}}
        if png:
            self.gltf["images"].append({"name": png.stem, "mimeType": "image/png",
                                        "bufferView": self._view(png.read_bytes())})
            self.gltf["textures"].append({"sampler": 0, "source": len(self.gltf["images"]) - 1})
            mat["pbrMetallicRoughness"]["baseColorTexture"] = {"index": len(self.gltf["textures"]) - 1}
            mat["alphaMode"] = "MASK"
            mat["alphaCutoff"] = 0.5
        else:
            mat["pbrMetallicRoughness"]["baseColorFactor"] = [1.0, 0.0, 1.0, 1.0]
        self.gltf["materials"].append(mat)
        self.materials[key] = len(self.gltf["materials"]) - 1
        return self.materials[key]

    def add_mesh(self, name, quads):
        """quads: iterable of (face_name, pos[4], uv[4], png or None)."""
        by_mat = {}
        for face, pos, uvs, png in quads:
            by_mat.setdefault(self.material(png), []).append((face, pos, uvs))
        prims = []
        for mat, faces in by_mat.items():
            P, N, T, I = [], [], [], []
            for face, pos, uvs in faces:
                base = len(P)
                P += pos
                T += uvs
                N += [tuple(float(c) for c in NORMALS[face])] * 4
                I += [base, base + 3, base + 2, base, base + 2, base + 1]  # TL,BL,BR / TL,BR,TR: CCW outside
            prims.append({"attributes": {"POSITION": self._accessor(P, 5126, "VEC3", 34962, True),
                                         "NORMAL": self._accessor(N, 5126, "VEC3", 34962),
                                         "TEXCOORD_0": self._accessor(T, 5126, "VEC2", 34962)},
                          "indices": self._accessor(I, 5125, "SCALAR", 34963), "material": mat})
        self.gltf["meshes"].append({"name": name, "primitives": prims})
        self.gltf["nodes"].append({"name": name, "mesh": len(self.gltf["meshes"]) - 1})
        self.gltf["scenes"][0]["nodes"].append(len(self.gltf["nodes"]) - 1)

    def write(self, path):
        for key in ("textures", "images"):
            if not self.gltf[key]:
                del self.gltf[key]
        while len(self.bin) % 4:
            self.bin.append(0)
        self.gltf["buffers"] = [{"byteLength": len(self.bin)}]
        js = json.dumps(self.gltf, separators=(",", ":")).encode()
        js += b" " * (-len(js) % 4)
        total = 12 + 8 + len(js) + 8 + len(self.bin)
        path.parent.mkdir(parents=True, exist_ok=True)
        with open(path, "wb") as f:
            f.write(struct.pack("<III", 0x46546C67, 2, total))
            f.write(struct.pack("<II", len(js), 0x4E4F534A) + js)
            f.write(struct.pack("<II", len(self.bin), 0x004E4942) + self.bin)


def engine_quads(textures, elements, stage, progress, offset):
    env = {"progress_size": progress_size(progress)}
    for el in elements:
        if not isinstance(el.get("faces"), dict) or not el["faces"]:
            sys.exit(f"element {el.get('name')!r} has no faces (only plain cuboids are supported)")
        unknown = set(el) - SUPPORTED_ELEMENT_KEYS
        unknown |= {k for f in el["faces"].values() for k in f} - SUPPORTED_FACE_KEYS
        if unknown:
            sys.exit(f"element {el.get('name')!r} uses unsupported keys {sorted(unknown)}")
        a = [eval_number(v, env) for v in el["from"]]
        b = [eval_number(v, env) for v in el["to"]]
        degenerate = [b[i] - a[i] < 1e-6 for i in range(3)]
        faces = {}
        for name, f in el["faces"].items():
            # skip faces of zero area (the chamber at rest has no height)
            spans = {"north": (0, 1), "south": (0, 1), "west": (1, 2), "east": (1, 2),
                     "up": (0, 2), "down": (0, 2)}[name]
            if any(degenerate[i] for i in spans):
                continue
            faces[name] = ([eval_number(v, env) for v in f["uv"]],
                           resolve_texture(f["texture"], textures, stage))
        yield from box_faces(a, b, faces, offset)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--variant", default="engine_stone", help="compat_models file name (default engine_stone)")
    ap.add_argument("--stage", default="blue", choices=["blue", "green", "yellow", "red", "black"],
                    help="trunk heat colour (default blue)")
    ap.add_argument("--out", type=Path, help="output .glb (default build/blender/<variant>.glb)")
    args = ap.parse_args()

    textures, elements, variables = load_model(args.variant)
    check_variables(variables)
    out = args.out or ROOT / "build/blender" / f"{args.variant}.glb"

    glb = GlbBuilder()
    glb.add_mesh("engine_rest", engine_quads(textures, elements, args.stage, 0.0, 0.0))
    glb.add_mesh("engine_extended", engine_quads(textures, elements, args.stage, 0.5, EXTENDED_OFFSET_X))
    # 1 px cube resting on the ground just past the rest pose's east edge (block x 17..18).
    voxel = [(name, pos, uvs, None) for name, pos, uvs, _ in
             box_faces((17, 0, 7.5), (18, 1, 8.5), {n: ([0, 0, 16, 16], None) for n in NORMALS}, 0.0)]
    glb.add_mesh("voxel_1px", voxel)
    glb.write(out)
    print(out)


if __name__ == "__main__":
    main()
