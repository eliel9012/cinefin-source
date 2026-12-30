"""Packs the Vision Pro cinema room into the glTF file the Android XR app loads.

    Blender -b --factory-startup --python-exit-code 1 -P android/tools/build_cinema_glb.py -- [--preview still.png]

Input is the baked room under Labstream/Platforms/visionOS/Cinema/Resources (made by
scripts/cinefin-build-room.py). The light is already in the textures, so both materials are unlit
and double sided (the source faces do not all wind the same way). Coordinates stay in metres,
Y up, with the seated viewer's floor at the origin, as in CinemaRoomLayout.swift.

Room model: "movie theater_[interior]" by Comicaroid (yuuuusukeeee), CC BY 4.0, modified.
"""
import argparse
import math
import sys
import tempfile
from pathlib import Path

import bpy
from mathutils import Matrix, Vector

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "Labstream/Platforms/visionOS/Cinema/Resources"
OUTPUT = ROOT / "android/app/src/main/assets/xr/cinema_room.glb"


def jpeg(path, folder):
    """The baked PNGs are large; JPEG keeps the package small with no visible banding."""
    image = bpy.data.images.load(str(path))
    target = Path(folder) / (path.stem + ".jpg")
    scene = bpy.context.scene
    scene.render.image_settings.file_format = "JPEG"
    scene.render.image_settings.quality = 90
    scene.view_settings.view_transform = "Standard"
    image.save_render(str(target), scene=scene)
    bpy.data.images.remove(image)
    return bpy.data.images.load(str(target))


def unlit(name, image):
    material = bpy.data.materials.new(name)
    material.use_nodes = True
    material.use_backface_culling = False
    tree = material.node_tree
    tree.nodes.clear()
    texture = tree.nodes.new("ShaderNodeTexImage")
    texture.image = image
    output = tree.nodes.new("ShaderNodeOutputMaterial")
    # A colour wired straight to the surface is what the glTF exporter writes as KHR_materials_unlit.
    tree.links.new(texture.outputs["Color"], output.inputs["Surface"])
    return material


def preview(path):
    """One still from the last-row seat, with a flat colour standing in for the film."""
    screen = bpy.data.materials.new("film")
    screen.use_nodes = True
    tree = screen.node_tree
    tree.nodes.clear()
    emission = tree.nodes.new("ShaderNodeEmission")
    emission.inputs["Color"].default_value = (0.1, 0.25, 0.6, 1)
    output = tree.nodes.new("ShaderNodeOutputMaterial")
    tree.links.new(emission.outputs[0], output.inputs["Surface"])
    # CinemaRoomLayout.theaterScreenCenter for a 16:9 film, in Blender's Z-up axes.
    bpy.ops.mesh.primitive_plane_add(size=1, location=(-0.1875, 9.65, 1.425), rotation=(math.pi / 2, 0, 0))
    plane = bpy.context.object
    plane.scale = (3.0 * 16 / 9, 3.0, 1)
    plane.data.materials.append(screen)

    camera = bpy.data.cameras.new("seat")
    camera.angle = math.radians(95)
    eye = bpy.data.objects.new("seat", camera)
    eye.location = Vector((0, 0, 1.2))
    eye.rotation_euler = (math.pi / 2, 0, 0)
    scene = bpy.context.scene
    scene.collection.objects.link(eye)
    scene.camera = eye
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 8
    scene.world = bpy.data.worlds.new("black")
    scene.world.use_nodes = True
    next(n for n in scene.world.node_tree.nodes if n.type == "BACKGROUND").inputs[1].default_value = 0
    scene.view_settings.view_transform = "Standard"
    scene.render.resolution_x, scene.render.resolution_y = 1600, 1000
    scene.render.image_settings.file_format = "PNG"
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--preview")
    args = parser.parse_args(sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else [])

    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.wm.usd_import(filepath=str(SOURCE / "cinema_room.usdc"))
    meshes = {o.name.split(".")[0]: o for o in bpy.data.objects if o.type == "MESH"}

    with tempfile.TemporaryDirectory() as folder:
        for part in ("near", "far"):
            obj = meshes[part]
            mesh = obj.data
            # The file's points are Y up and Blender takes them as they are: stand the room up,
            # so the exporter's own Z up to Y up turn gives back the original coordinates.
            mesh.transform(Matrix.Rotation(math.pi / 2, 4, "X") @ obj.matrix_world)
            obj.parent = None
            obj.matrix_world = Matrix.Identity(4)
            mesh.materials.clear()
            mesh.materials.append(unlit(part, jpeg(SOURCE / f"cinema_room_{part}.png", folder)))
        OUTPUT.parent.mkdir(parents=True, exist_ok=True)
        bpy.ops.export_scene.gltf(filepath=str(OUTPUT), export_format="GLB", export_yup=True,
                                  export_normals=False, export_animations=False)
        print(f"RESULT {OUTPUT} {OUTPUT.stat().st_size} bytes")

        if args.preview:
            # Render what was written, not the scene it came from.
            bpy.ops.wm.read_factory_settings(use_empty=True)
            bpy.ops.import_scene.gltf(filepath=str(OUTPUT))
            preview(args.preview)


main()
