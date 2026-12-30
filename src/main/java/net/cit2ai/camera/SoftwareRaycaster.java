package net.cit2ai.camera;

import java.awt.image.BufferedImage;

public final class SoftwareRaycaster {
    private static final CameraMath.Vec3 SUN = new CameraMath.Vec3(0.35, 0.85, 0.25).normalize();

    private final VoxelView world;
    private final TextureAtlas textures;
    private final double maxDistance;
    private final double fogStart;
    private final double fovDegrees;

    public SoftwareRaycaster(VoxelView world, TextureAtlas textures, double maxDistance, double fogStart, double fovDegrees) {
        this.world = world;
        this.textures = textures == null ? TextureAtlas.empty() : textures;
        this.maxDistance = maxDistance;
        this.fogStart = fogStart;
        this.fovDegrees = fovDegrees;
    }

    public BufferedImage render(double eyeX, double eyeY, double eyeZ, double yaw, double pitch, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                CameraMath.Vec3 dir = CameraMath.pixelRay(yaw, pitch, fovDegrees, width, height, x, y);
                image.setRGB(x, y, trace(eyeX, eyeY, eyeZ, dir));
            }
        }
        return image;
    }

    int trace(double ox, double oy, double oz, CameraMath.Vec3 dir) {
        int x = floor(ox);
        int y = floor(oy);
        int z = floor(oz);
        int stepX = dir.x() > 0 ? 1 : -1;
        int stepY = dir.y() > 0 ? 1 : -1;
        int stepZ = dir.z() > 0 ? 1 : -1;
        double tDeltaX = dir.x() == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dir.x());
        double tDeltaY = dir.y() == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dir.y());
        double tDeltaZ = dir.z() == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dir.z());
        double tMaxX = intBound(ox, dir.x());
        double tMaxY = intBound(oy, dir.y());
        double tMaxZ = intBound(oz, dir.z());
        int faceNx = 0;
        int faceNy = 0;
        int faceNz = 0;
        double travelled = 0;
        int accum = 0;
        double remaining = 1.0;

        VoxelView.Sample start = world.sample(x, y, z);
        if (!start.air()) {
            if (start.occludes()) {
                return shade(start, ox, oy, oz, 0, 0, 1, 0, dir);
            }
            int startColor = shade(start, ox, oy, oz, 0, 0, 1, 0, dir);
            int startAlpha = BlockAppearance.alpha(start.material());
            if (startAlpha >= 250) {
                return blend(accum, remaining, startColor, 1.0, dir, 0);
            }
            double startOpacity = startAlpha / 255.0;
            accum = blendRgb(accum, remaining, startColor, startOpacity);
            remaining *= (1.0 - startOpacity);
        }

        while (travelled <= maxDistance) {
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    x += stepX;
                    travelled = tMaxX;
                    tMaxX += tDeltaX;
                    faceNx = -stepX;
                    faceNy = 0;
                    faceNz = 0;
                } else {
                    z += stepZ;
                    travelled = tMaxZ;
                    tMaxZ += tDeltaZ;
                    faceNx = 0;
                    faceNy = 0;
                    faceNz = -stepZ;
                }
            } else if (tMaxY < tMaxZ) {
                y += stepY;
                travelled = tMaxY;
                tMaxY += tDeltaY;
                faceNx = 0;
                faceNy = -stepY;
                faceNz = 0;
            } else {
                z += stepZ;
                travelled = tMaxZ;
                tMaxZ += tDeltaZ;
                faceNx = 0;
                faceNy = 0;
                faceNz = -stepZ;
            }
            if (travelled > maxDistance) {
                break;
            }
            VoxelView.Sample sample = world.sample(x, y, z);
            if (sample.air()) {
                continue;
            }
            double hitX = ox + dir.x() * travelled;
            double hitY = oy + dir.y() * travelled;
            double hitZ = oz + dir.z() * travelled;
            int color = shade(sample, hitX, hitY, hitZ, faceNx, faceNy, faceNz, travelled, dir);
            int alpha = BlockAppearance.alpha(sample.material());
            if (sample.occludes() || alpha >= 250) {
                return blend(accum, remaining, color, 1.0, dir, travelled);
            }
            double opacity = alpha / 255.0;
            accum = blendRgb(accum, remaining, color, opacity);
            remaining *= (1.0 - opacity);
            if (remaining < 0.04) {
                return fog(accum, dir, travelled);
            }
        }
        int sky = skyColor(dir);
        if (remaining < 0.999) {
            return fog(blendRgb(accum, remaining, sky, remaining), dir, Math.min(travelled, maxDistance));
        }
        return fog(sky, dir, maxDistance);
    }

    private int shade(
            VoxelView.Sample sample,
            double hitX,
            double hitY,
            double hitZ,
            int faceNx,
            int faceNy,
            int faceNz,
            double distance,
            CameraMath.Vec3 dir
    ) {
        int base = sample.argb();
        if (textures.available()) {
            double u;
            double v;
            if (faceNy != 0) {
                u = fract(hitX);
                v = fract(hitZ);
            } else if (faceNx != 0) {
                u = fract(hitZ);
                v = 1.0 - fract(hitY);
            } else {
                u = fract(hitX);
                v = 1.0 - fract(hitY);
            }
            Integer texel = textures.sample(BlockAppearance.textureName(sample.material(), faceNy), u, v);
            if (texel != null && ((texel >>> 24) & 0xFF) > 8) {
                base = texel | 0xFF000000;
            }
        }
        double ndotl = Math.max(0.0, faceNx * SUN.x() + faceNy * SUN.y() + faceNz * SUN.z());
        double light = 0.38 + 0.62 * ndotl;
        double sky = Math.max(sample.skyLight(), sample.blockLight()) / 15.0;
        light *= 0.45 + 0.55 * sky;
        if (faceNy < 0) {
            light *= 0.72;
        }
        int shaded = scale(base, light);
        return fog(shaded, dir, distance);
    }

    private int skyColor(CameraMath.Vec3 dir) {
        double t = clamp(0.5 + 0.5 * dir.y(), 0.0, 1.0);
        int horizon = 0xFFC5D8EE;
        int zenith = 0xFF6EA0D8;
        return lerp(horizon, zenith, t);
    }

    private int fog(int color, CameraMath.Vec3 dir, double distance) {
        if (distance <= fogStart) {
            return color | 0xFF000000;
        }
        double span = Math.max(1.0, maxDistance - fogStart);
        double amount = clamp((distance - fogStart) / span, 0.0, 1.0);
        return lerp(color, skyColor(dir), amount * 0.85);
    }

    private static int blend(int accum, double remaining, int color, double opacity, CameraMath.Vec3 dir, double distance) {
        int mixed = remaining >= 0.999 ? color : blendRgb(accum, remaining, color, opacity);
        return mixed;
    }

    private static int blendRgb(int accum, double remaining, int color, double opacity) {
        double weight = remaining * opacity;
        int ar = (accum >> 16) & 0xFF;
        int ag = (accum >> 8) & 0xFF;
        int ab = accum & 0xFF;
        int br = (color >> 16) & 0xFF;
        int bg = (color >> 8) & 0xFF;
        int bb = color & 0xFF;
        int r = clampByte((int) Math.round(ar + br * weight));
        int g = clampByte((int) Math.round(ag + bg * weight));
        int b = clampByte((int) Math.round(ab + bb * weight));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int scale(int argb, double factor) {
        int r = clampByte((int) Math.round(((argb >> 16) & 0xFF) * factor));
        int g = clampByte((int) Math.round(((argb >> 8) & 0xFF) * factor));
        int b = clampByte((int) Math.round((argb & 0xFF) * factor));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int lerp(int a, int b, double t) {
        double u = 1.0 - t;
        int r = clampByte((int) Math.round(((a >> 16) & 0xFF) * u + ((b >> 16) & 0xFF) * t));
        int g = clampByte((int) Math.round(((a >> 8) & 0xFF) * u + ((b >> 8) & 0xFF) * t));
        int bl = clampByte((int) Math.round((a & 0xFF) * u + (b & 0xFF) * t));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static double intBound(double origin, double dir) {
        if (dir == 0) {
            return Double.POSITIVE_INFINITY;
        }
        if (dir > 0) {
            return (Math.floor(origin) + 1.0 - origin) / dir;
        }
        return (origin - Math.floor(origin)) / -dir;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static double fract(double value) {
        return value - Math.floor(value);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampByte(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
