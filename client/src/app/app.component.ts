import {
  AfterViewInit,
  Component,
  ElementRef,
  NgZone,
  OnDestroy,
  ViewChild,
} from "@angular/core";
import { FreeCamera } from "@babylonjs/core/Cameras/freeCamera";
import { Color3, Color4, Vector2, Vector3 } from "@babylonjs/core/Maths/math";
import { Engine } from "@babylonjs/core/Engines/engine";
import { DirectionalLight } from "@babylonjs/core/Lights/directionalLight";
import { HemisphericLight } from "@babylonjs/core/Lights/hemisphericLight";
import { StandardMaterial } from "@babylonjs/core/Materials/standardMaterial";
import { Mesh } from "@babylonjs/core/Meshes/mesh";
import { MeshBuilder } from "@babylonjs/core/Meshes/meshBuilder";
import { Scene } from "@babylonjs/core/scene";
import { DynamicTexture } from "@babylonjs/core/Materials/Textures/dynamicTexture";
import { Texture } from "@babylonjs/core/Materials/Textures/texture";
import { WaterMaterial } from "@babylonjs/materials/water/waterMaterial";

@Component({
  selector: "app-root",
  templateUrl: "./app.component.html",
  styleUrl: "./app.component.css",
})
export class AppComponent implements AfterViewInit, OnDestroy {
  @ViewChild("renderCanvas", { static: true })
  private readonly renderCanvas!: ElementRef<HTMLCanvasElement>;

  private engine?: Engine;
  private scene?: Scene;

  private readonly resizeScene = (): void => {
    this.engine?.resize();
  };

  constructor(private readonly ngZone: NgZone) {}

  ngAfterViewInit(): void {
    this.ngZone.runOutsideAngular(() => {
      this.createScene(this.renderCanvas.nativeElement);
      window.addEventListener("resize", this.resizeScene);
      const frameIntervalMs = 1000 / 30;
      let lastRenderTime = 0;

      this.engine?.runRenderLoop(() => {
        const now = performance.now();

        if (now - lastRenderTime < frameIntervalMs) {
          return;
        }

        lastRenderTime = now;
        this.scene?.render();
      });
    });
  }

  ngOnDestroy(): void {
    window.removeEventListener("resize", this.resizeScene);
    this.scene?.dispose();
    this.engine?.dispose();
  }

  private createScene(canvas: HTMLCanvasElement): void {
    this.engine = new Engine(canvas, true, {
      adaptToDeviceRatio: true,
      preserveDrawingBuffer: true,
      stencil: true,
    });

    this.scene = new Scene(this.engine);
    this.scene.clearColor = new Color4(0.31, 0.67, 0.9, 1);

    const camera = new FreeCamera(
      "main-camera",
      new Vector3(0, -0.4, -6),
      this.scene,
    );
    camera.setTarget(new Vector3(0, 1.2, 20));
    camera.fov = 0.9;
    camera.minZ = 0.1;
    this.scene.activeCamera = camera;

    const baseCameraY = camera.position.y;
    const baseCameraRoll = camera.rotation.z;
    let cameraMotionTime = 0;

    this.scene.onBeforeRenderObservable.add(() => {
      cameraMotionTime += this.engine!.getDeltaTime() / 1000;
      camera.position.y =
        baseCameraY +
        Math.sin(cameraMotionTime * 0.72) * 0.035 +
        Math.sin(cameraMotionTime * 1.17) * 0.012;
      camera.rotation.z =
        baseCameraRoll +
        Math.sin(cameraMotionTime * 0.48) * (0.25 * Math.PI / 180);
    });

    const sky = MeshBuilder.CreateSphere(
      "day-sky",
      {
        diameter: 800,
        segments: 32,
        sideOrientation: Mesh.BACKSIDE,
      },
      this.scene,
    );
    sky.infiniteDistance = true;
    sky.isPickable = false;

    const skyMaterial = new StandardMaterial("day-sky-material", this.scene);
    skyMaterial.disableLighting = true;
    skyMaterial.disableDepthWrite = true;
    skyMaterial.backFaceCulling = false;
    skyMaterial.diffuseColor = Color3.Black();
    skyMaterial.emissiveColor = new Color3(0.2, 0.58, 0.86);
    sky.material = skyMaterial;

    this.createMinecraftClouds(this.scene);

    const sunPosition = new Vector3(4.5, 60, 220);
    const sun = MeshBuilder.CreatePlane(
      "sun",
      {
        size: 20,
        sideOrientation: Mesh.DOUBLESIDE,
      },
      this.scene,
    );
    sun.position = sunPosition;
    sun.billboardMode = Mesh.BILLBOARDMODE_ALL;
    sun.isPickable = false;

    const sunMaterial = new StandardMaterial("sun-material", this.scene);
    sunMaterial.disableLighting = true;
    sunMaterial.diffuseColor = Color3.Black();
    sunMaterial.emissiveColor = new Color3(1, 0.88, 0.42);
    sun.material = sunMaterial;

    const light = new HemisphericLight(
      "main-light",
      new Vector3(0.25, 1, -0.4),
      this.scene,
    );
    light.intensity = 0.42;
    light.groundColor = new Color3(0.18, 0.2, 0.28);

    const sunlight = new DirectionalLight(
      "sunlight",
      sunPosition.negate().normalize(),
      this.scene,
    );
    sunlight.intensity = 1.15;
    sunlight.diffuse = new Color3(1, 0.9, 0.68);
    sunlight.specular = new Color3(1, 0.92, 0.74);

    const sea = MeshBuilder.CreateGround(
      "sea",
      {
        width: 1200,
        height: 1200,
        subdivisions: 128,
      },
      this.scene,
    );
    sea.position.y = -1.4;

    const waterMaterial = new WaterMaterial(
      "sea-water-material",
      this.scene,
      new Vector2(512, 512),
    );
    waterMaterial.bumpTexture = this.createOceanNormalTexture(this.scene);
    waterMaterial.waterColor = new Color3(0.02, 0.25, 0.48);
    waterMaterial.waterColor2 = new Color3(0.04, 0.37, 0.62);
    waterMaterial.diffuseColor = new Color3(0.04, 0.31, 0.55);
    waterMaterial.specularColor = new Color3(0.55, 0.68, 0.75);
    waterMaterial.specularPower = 96;
    waterMaterial.colorBlendFactor = 0.68;
    waterMaterial.colorBlendFactor2 = 0.42;
    waterMaterial.bumpHeight = 0.28;
    waterMaterial.waveHeight = 0.32;
    waterMaterial.waveLength = 0.65;
    waterMaterial.waveSpeed = 0.55;
    waterMaterial.waveCount = 18;
    waterMaterial.windForce = 5;
    waterMaterial.windDirection = new Vector2(1, 0.35);
    waterMaterial.bumpSuperimpose = true;
    waterMaterial.bumpAffectsReflection = true;
    waterMaterial.fresnelSeparate = true;
    waterMaterial.addToRenderList(sky);
    waterMaterial.addToRenderList(sun);
    sea.material = waterMaterial;

    this.engine.resize();
  }

  private createMinecraftClouds(scene: Scene): void {
    const cloudMaterial = new StandardMaterial("cloud-material", scene);
    cloudMaterial.disableLighting = true;
    cloudMaterial.diffuseColor = Color3.Black();
    cloudMaterial.emissiveColor = new Color3(0.96, 0.98, 1);
    cloudMaterial.alpha = 0.5;

    let randomState = 0x4d43534b;
    const random = (): number => {
      randomState = (randomState * 1664525 + 1013904223) >>> 0;
      return randomState / 0x100000000;
    };

    for (let cloudIndex = 0; cloudIndex < 18; cloudIndex += 1) {
      const distance = 45 + random() * 135;
      const centerX = (random() - 0.5) * distance * 1.25;
      const centerY = 12 + random() * 26;
      const blockCount = 3 + Math.floor(random() * 5);

      for (let blockIndex = 0; blockIndex < blockCount; blockIndex += 1) {
        const cloud = MeshBuilder.CreateBox(
          `cloud-${cloudIndex}-${blockIndex}`,
          {
            width: 8 + Math.floor(random() * 4) * 4,
            height: 1.4,
            depth: 5 + Math.floor(random() * 3) * 3,
          },
          scene,
        );
        cloud.position = new Vector3(
          centerX + (Math.floor(random() * 5) - 2) * 5,
          centerY + Math.floor(random() * 2) * 1.4,
          distance + (Math.floor(random() * 5) - 2) * 4,
        );
        cloud.material = cloudMaterial;
        cloud.isPickable = false;
      }
    }
  }

  private createOceanNormalTexture(scene: Scene): DynamicTexture {
    const size = 512;
    const texture = new DynamicTexture(
      "ocean-water-normal-texture",
      { width: size, height: size },
      scene,
      true,
    );
    const context = texture.getContext() as CanvasRenderingContext2D;
    const imageData = context.createImageData(size, size);
    const pixels = imageData.data;
    const tau = Math.PI * 2;

    const heightAt = (x: number, y: number): number =>
      Math.sin((x * 3 + y) * tau / size) * 0.55 +
      Math.sin((x * 7 - y * 4) * tau / size) * 0.3 +
      Math.sin((x * 13 + y * 9) * tau / size) * 0.15;

    for (let y = 0; y < size; y += 1) {
      for (let x = 0; x < size; x += 1) {
        const left = heightAt((x - 1 + size) % size, y);
        const right = heightAt((x + 1) % size, y);
        const up = heightAt(x, (y - 1 + size) % size);
        const down = heightAt(x, (y + 1) % size);
        const normalX = (left - right) * 2.4;
        const normalY = (up - down) * 2.4;
        const normalLength = Math.sqrt(
          normalX * normalX + normalY * normalY + 1,
        );
        const pixelIndex = (y * size + x) * 4;

        pixels[pixelIndex] = Math.round(
          (normalX / normalLength * 0.5 + 0.5) * 255,
        );
        pixels[pixelIndex + 1] = Math.round(
          (normalY / normalLength * 0.5 + 0.5) * 255,
        );
        pixels[pixelIndex + 2] = Math.round(
          (1 / normalLength * 0.5 + 0.5) * 255,
        );
        pixels[pixelIndex + 3] = 255;
      }
    }

    context.putImageData(imageData, 0, 0);
    texture.wrapU = Texture.WRAP_ADDRESSMODE;
    texture.wrapV = Texture.WRAP_ADDRESSMODE;
    texture.updateSamplingMode(Texture.BILINEAR_SAMPLINGMODE);
    texture.update(false);
    return texture;
  }
}
