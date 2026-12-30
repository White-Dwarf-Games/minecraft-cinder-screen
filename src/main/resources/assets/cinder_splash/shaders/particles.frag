#version 150

in vec2 vLocal;
in vec4 vColor;
in float vKind;
out vec4 fragColor;

void main() {
    float r2 = dot(vLocal, vLocal);
    if (r2 > 1.0) {
        discard;
    }
    float shape;
    if (vKind < 0.5) {
        // Ember: hot core with a soft round halo.
        float core = exp(-r2 * 10.0);
        float halo = exp(-r2 * 3.0) * 0.30;
        shape = (core + halo) * (1.0 - r2);
    } else if (vKind < 1.5) {
        // Spark: tight across, softer along the stroke.
        float cx = exp(-(vLocal.x * vLocal.x) * 10.0);
        float cy = exp(-(vLocal.y * vLocal.y) * 2.4);
        shape = cx * cy * (1.0 - r2) * 1.45;
    } else {
        // Ash: very soft flake.
        shape = pow(1.0 - r2, 2.2) * 0.8;
    }
    float a = vColor.a * shape;
    fragColor = vec4(vColor.rgb * a, a);
}
