"""Builds the Cinelume theater from its source assets, with its light baked into textures.

Run headless (the source model and textures are listed in Assets/CREDITOS.md):

    Blender -b --factory-startup --python-exit-code 1 -P scripts/cinefin-build-room.py -- \
        --model interior.glb --textures <dir> --out <dir> [--size 4096] [--samples 512]

The app draws the result unlit and tints it with the film and the house lights, so the room needs
no real-time lights. Writes `cinema_room.usdc`, `cinema_room_near.png` (the seats around the viewer,
which need the most detail), `cinema_room_far.png` (everything else), and `cinema_room_layout.json`.
"""
import argparse
import json
import math
import sys

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector

# Measured on the source model. Seats are 0.44 apart and rows 0.85 apart, so 1.25 gives the real
# 0.55 m seat and 1.06 m row. The viewer takes the seat in the last row closest to the screen's
# center that has a neighbor on both sides.
SCALE = 1.25
SOURCE_EYE = Vector((-69.62, 30.2, 1.97))
EYE_HEIGHT = 1.2
NEAR_RADIUS = 2.4
SOURCE_SCREEN_X = -69.47
SOURCE_SCREEN_Y = 22.46
SOURCE_SCREEN_Z = 2.15
SCREEN_MAX_WIDTH = 6.4
SCREEN_MAX_HEIGHT = 3.0
SOURCE_SCREEN_MATERIAL = "color_white"
FABRIC_SEAT = "color_brown"
EXIT_SIGN = "material"
CEILING_FIXTURES = "color_grey"


def to_app_space(source):
    """Source is Z-up, looking down -Y from the seats. The app is Y-up, looking down -Z."""
    d = (source - SOURCE_EYE) * SCALE
    return Vector((-d.x, d.z + EYE_HEIGHT, d.y))


APP_FROM_SOURCE = Matrix(((-SCALE, 0, 0, SCALE * SOURCE_EYE.x),
                          (0, 0, SCALE, EYE_HEIGHT - SCALE * SOURCE_EYE.z),
                          (0, SCALE, 0, -SCALE * SOURCE_EYE.y),
                          (0, 0, 0, 1)))


def parse_args():
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", required=True)
    parser.add_argument("--textures", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--size", type=int, default=4096)
    parser.add_argument("--samples", type=int, default=512)
    return parser.parse_args(sys.argv[sys.argv.index("--") + 1:])


def configure_cycles(samples):
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = samples
    scene.cycles.use_denoising = False
    scene.cycles.max_bounces = 6
    try:
        prefs = bpy.context.preferences.addons["cycles"].preferences
        prefs.compute_device_type = "METAL"
        prefs.get_devices()
        for device in prefs.devices:
            device.use = True
        scene.cycles.device = "GPU"
    except Exception as error:
        print(f"Using the CPU: {error}")
    scene.world = bpy.data.worlds.new("black")
    scene.world.use_nodes = True
    scene.world.node_tree.nodes["Background"].inputs[1].default_value = 0


def tiled(tree, path, scale_meters, non_color=False):
    """An image repeated along the three axes, so the meshes need no UVs of their own to carry it."""
    coord = tree.nodes.new("ShaderNodeTexCoord")
    mapping = tree.nodes.new("ShaderNodeMapping")
    mapping.inputs["Scale"].default_value = (1 / scale_meters,) * 3
    tree.links.new(coord.outputs["Object"], mapping.inputs["Vector"])
    image = tree.nodes.new("ShaderNodeTexImage")
    image.image = bpy.data.images.load(path, check_existing=True)
    image.projection = "BOX"
    image.projection_blend = 0.25
    if non_color:
        image.image.colorspace_settings.name = "Non-Color"
    tree.links.new(mapping.outputs["Vector"], image.inputs["Vector"])
    return image


def dress_material(material, textures):
    material.use_nodes = True
    tree = material.node_tree
    bsdf = next(node for node in tree.nodes if node.type == "BSDF_PRINCIPLED")
    base = bsdf.inputs["Base Color"].default_value[:3]
    if material.name == FABRIC_SEAT:
        color = tiled(tree, f"{textures}/velour_velvet_diff.jpg", 0.35)
        tint = tree.nodes.new("ShaderNodeRGB")
        tint.outputs[0].default_value = (0.42, 0.03, 0.045, 1)
        mix = tree.nodes.new("ShaderNodeMixRGB")
        mix.blend_type = "MULTIPLY"
        mix.inputs[0].default_value = 1
        tree.links.new(tint.outputs[0], mix.inputs[1])
        tree.links.new(color.outputs[0], mix.inputs[2])
        tree.links.new(mix.outputs[0], bsdf.inputs["Base Color"])
        bsdf.inputs["Roughness"].default_value = 0.92
        bsdf.inputs["Sheen Weight"].default_value = 1
        bsdf.inputs["Sheen Tint"].default_value = (1, 0.25, 0.28, 1)
        normal_map = tiled(tree, f"{textures}/velour_velvet_nor.jpg", 0.35, non_color=True)
    elif material.name == EXIT_SIGN:
        bsdf.inputs["Emission Color"].default_value = (0.03, 0.75, 0.2, 1)
        bsdf.inputs["Emission Strength"].default_value = 3
        return
    elif material.name == CEILING_FIXTURES:
        bsdf.inputs["Emission Color"].default_value = (1, 0.72, 0.42, 1)
        bsdf.inputs["Emission Strength"].default_value = 1.4
        return
    else:
        # The floor takes carpet and the rest takes cloth, chosen by which way each face looks.
        geometry = tree.nodes.new("ShaderNodeNewGeometry")
        separate = tree.nodes.new("ShaderNodeSeparateXYZ")
        tree.links.new(geometry.outputs["True Normal"], separate.inputs[0])
        is_floor = tree.nodes.new("ShaderNodeMath")
        is_floor.operation = "GREATER_THAN"
        is_floor.inputs[1].default_value = 0.85
        tree.links.new(separate.outputs["Y"], is_floor.inputs[0])

        carpet = tiled(tree, f"{textures}/dirty_carpet_diff.jpg", 1.4)
        tone = tree.nodes.new("ShaderNodeRGB")
        tone.outputs[0].default_value = (0.09, 0.075, 0.11, 1)
        carpet_mix = tree.nodes.new("ShaderNodeMixRGB")
        carpet_mix.blend_type = "MULTIPLY"
        carpet_mix.inputs[0].default_value = 1
        tree.links.new(tone.outputs[0], carpet_mix.inputs[1])
        tree.links.new(carpet.outputs[0], carpet_mix.inputs[2])

        cloth = tiled(tree, f"{textures}/cotton_jersey_diff.jpg", 0.9)
        wall_tone = tree.nodes.new("ShaderNodeRGB")
        wall_tone.outputs[0].default_value = (*[min(1, c * 1.3) for c in base], 1)
        wall_mix = tree.nodes.new("ShaderNodeMixRGB")
        wall_mix.blend_type = "MULTIPLY"
        wall_mix.inputs[0].default_value = 1
        tree.links.new(wall_tone.outputs[0], wall_mix.inputs[1])
        tree.links.new(cloth.outputs[0], wall_mix.inputs[2])

        pick = tree.nodes.new("ShaderNodeMixRGB")
        tree.links.new(is_floor.outputs[0], pick.inputs[0])
        tree.links.new(wall_mix.outputs[0], pick.inputs[1])
        tree.links.new(carpet_mix.outputs[0], pick.inputs[2])
        tree.links.new(pick.outputs[0], bsdf.inputs["Base Color"])
        bsdf.inputs["Roughness"].default_value = 0.95
        normal_map = tiled(tree, f"{textures}/cotton_jersey_nor.jpg", 0.9, non_color=True)

    normal = tree.nodes.new("ShaderNodeNormalMap")
    normal.inputs["Strength"].default_value = 0.6
    tree.links.new(normal_map.outputs[0], normal.inputs["Color"])
    tree.links.new(normal.outputs[0], bsdf.inputs["Normal"])


def world_center(obj):
    corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
    return sum(corners, Vector()) / 8


def simplify(obj):
    """Speaker grilles and ceiling rings hold most of the source's faces, for detail nobody sees."""
    faces = len(obj.data.polygons)
    if faces < 1500:
        return
    modifier = obj.modifiers.new("simplify", "DECIMATE")
    modifier.ratio = max(0.08, 400 / faces)
    bpy.context.view_layer.objects.active = obj
    bpy.ops.object.modifier_apply(modifier=modifier.name)


def add_screen():
    """The light source for the bake only. The app puts the real video surface here."""
    material = bpy.data.materials.new("bake-screen")
    material.use_nodes = True
    bsdf = next(node for node in material.node_tree.nodes if node.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Base Color"].default_value = (0, 0, 0, 1)
    bsdf.inputs["Emission Color"].default_value = (0.82, 0.87, 1, 1)
    # Only the side facing the room gives light. The wall behind has to stay black, because it's
    # what shows beside a film narrower than the screen.
    geometry = material.node_tree.nodes.new("ShaderNodeNewGeometry")
    facing = material.node_tree.nodes.new("ShaderNodeMath")
    facing.operation = "MULTIPLY"
    facing.inputs[1].default_value = 9
    invert = material.node_tree.nodes.new("ShaderNodeMath")
    invert.operation = "SUBTRACT"
    invert.inputs[0].default_value = 1
    material.node_tree.links.new(geometry.outputs["Backfacing"], invert.inputs[1])
    material.node_tree.links.new(invert.outputs[0], facing.inputs[0])
    material.node_tree.links.new(facing.outputs[0], bsdf.inputs["Emission Strength"])
    half_w = SCREEN_MAX_WIDTH / SCALE / 2
    half_h = SCREEN_MAX_HEIGHT / SCALE / 2
    y = SOURCE_SCREEN_Y + 0.03
    x, z = SOURCE_SCREEN_X, SOURCE_SCREEN_Z
    mesh = bpy.data.meshes.new("bake-screen")
    mesh.from_pydata([(x - half_w, y, z - half_h), (x + half_w, y, z - half_h),
                      (x + half_w, y, z + half_h), (x - half_w, y, z + half_h)], [], [(3, 2, 1, 0)])
    mesh.materials.append(material)
    obj = bpy.data.objects.new("bake-screen", mesh)
    bpy.context.scene.collection.objects.link(obj)
    return obj


def add_room_spill():
    """Faint warm light above the back rows, like spill from the projection booth and the aisle.
    It's what keeps the neighboring seats readable when the film goes dark."""
    for position, watts in (((0.9, 2.9, 0.7), 26), ((-1.4, 2.9, 0.3), 16), ((1.6, 0.9, -1.0), 2.5)):
        light = bpy.data.lights.new("spill", "POINT")
        light.energy = watts
        light.color = (1, 0.78, 0.55)
        light.shadow_soft_size = 0.25
        obj = bpy.data.objects.new("spill", light)
        obj.location = position
        bpy.context.scene.collection.objects.link(obj)


def join(objects, name):
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    bpy.ops.object.join()
    joined = bpy.context.view_layer.objects.active
    joined.name = name
    joined.data.name = name
    return joined


def unwrap(obj, density_margin):
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    bpy.ops.object.mode_set(mode="EDIT")
    bm = bmesh.from_edit_mesh(obj.data)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=0.0001)
    bmesh.update_edit_mesh(obj.data)
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=math.radians(66), island_margin=density_margin)
    bpy.ops.object.mode_set(mode="OBJECT")


def bake(obj, size, path, exposure):
    image = bpy.data.images.new(obj.name, size, size, float_buffer=True)
    for material in obj.data.materials:
        tree = material.node_tree
        node = tree.nodes.new("ShaderNodeTexImage")
        node.image = image
        node.select = True
        tree.nodes.active = node
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    scene = bpy.context.scene
    scene.render.bake.margin = 8
    bpy.ops.object.bake(type="COMBINED", use_clear=True, margin=8)

    pixels = np.empty(size * size * 4, dtype=np.float32)
    image.pixels.foreach_get(pixels)
    rgb = pixels.reshape(size, size, 4)[:, :, :3] * exposure
    # Filmic shoulder, so the wall beside the screen rolls off instead of clipping.
    mapped = rgb / (rgb + 0.55) * 1.55
    # sRGB, dithered: the room lives in the bottom of the range, where 8 bits would band.
    encoded = np.where(mapped <= 0.0031308, mapped * 12.92, 1.055 * np.power(np.maximum(mapped, 1e-6), 1 / 2.4) - 0.055)
    noise = (np.random.random(encoded.shape) - 0.5) / 255
    encoded = np.clip(encoded + noise, 0, 1)
    out = np.dstack([encoded, np.ones((size, size), dtype=np.float32)]).astype(np.float32).ravel()
    result = bpy.data.images.new(obj.name + "-out", size, size)
    result.pixels.foreach_set(out)
    result.filepath_raw = path
    result.file_format = "PNG"
    result.save()


def main():
    args = parse_args()
    bpy.ops.wm.read_factory_settings(use_empty=True)
    configure_cycles(args.samples)
    bpy.ops.import_scene.gltf(filepath=args.model)

    meshes = [o for o in bpy.data.objects if o.type == "MESH"]
    for obj in list(meshes):
        if obj.data.materials and obj.data.materials[0].name == SOURCE_SCREEN_MATERIAL:
            bpy.data.objects.remove(obj)
            meshes.remove(obj)

    # Put everything in app space first, so distances and face directions mean meters and +Y up.
    bpy.ops.object.select_all(action="DESELECT")
    for obj in meshes:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    bpy.ops.object.parent_clear(type="CLEAR_KEEP_TRANSFORM")
    for obj in meshes:
        if obj.data.users > 1:
            obj.data = obj.data.copy()
        obj.data.transform(APP_FROM_SOURCE @ obj.matrix_world)
        obj.matrix_world = Matrix.Identity(4)
    for empty in [o for o in bpy.data.objects if o.type != "MESH"]:
        bpy.data.objects.remove(empty)

    for material in bpy.data.materials:
        dress_material(material, args.textures)
    for obj in meshes:
        simplify(obj)

    eye = Vector((0, EYE_HEIGHT, 0))
    near = [o for o in meshes if (world_center(o) - eye).length < NEAR_RADIUS and max(o.dimensions) < 1.2]
    far = [o for o in meshes if o not in near]
    near_mesh = join(near, "near")
    far_mesh = join(far, "far")

    # The bake's screen is in source space: move it along too.
    screen = add_screen()
    screen.data.transform(APP_FROM_SOURCE)

    add_room_spill()

    for obj in (near_mesh, far_mesh):
        for polygon in obj.data.polygons:
            polygon.use_smooth = False
    unwrap(near_mesh, 0.004)
    unwrap(far_mesh, 0.001)

    exposure = 1.0
    bake(near_mesh, args.size // 2, f"{args.out}/cinema_room_near.png", exposure)
    bake(far_mesh, args.size, f"{args.out}/cinema_room_far.png", exposure)

    bpy.data.objects.remove(screen)
    for obj in (near_mesh, far_mesh):
        obj.data.materials.clear()
    bpy.ops.object.select_all(action="SELECT")
    # Coordinates are already the app's, so the file must not convert them again.
    bpy.ops.wm.usd_export(filepath=f"{args.out}/cinema_room.usdc",
                          selected_objects_only=True,
                          export_materials=False,
                          export_uvmaps=True,
                          export_normals=True,
                          convert_orientation=False)
    from pxr import Usd, UsdGeom
    stage = Usd.Stage.Open(f"{args.out}/cinema_room.usdc")
    UsdGeom.SetStageUpAxis(stage, UsdGeom.Tokens.y)
    for prim in list(stage.Traverse()):
        if prim.GetTypeName() == "DomeLight":
            stage.RemovePrim(prim.GetPath())
    stage.GetRootLayer().Save()
    screen_center = to_app_space(Vector((SOURCE_SCREEN_X, SOURCE_SCREEN_Y, SOURCE_SCREEN_Z)))
    layout = {
        "screen_center": list(screen_center),
        "screen_max_width": SCREEN_MAX_WIDTH,
        "screen_max_height": SCREEN_MAX_HEIGHT,
        "row_spacing": 0.85 * SCALE,
        "riser_height": 0.3 * SCALE,
        "faces": {"near": len(near_mesh.data.polygons), "far": len(far_mesh.data.polygons)},
    }
    with open(f"{args.out}/cinema_room_layout.json", "w") as file:
        json.dump(layout, file, indent=2)
    print("RESULT", json.dumps(layout))


main()
