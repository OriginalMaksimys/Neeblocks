package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.NeeblocksMod;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** Optional Sodium 0.8.12 native terrain vertex effect. No vanilla terrain
 * shader is bound. Iris terrain programs can receive a separate supplemental
 * wind hook in memory; no shaderpack files are edited. */
public final class SodiumWind {
    private SodiumWind() {}
    private static final String POSITION="vec3 position = _vert_position + translation;";
    private static final String MAIN="void main() {";
    private static final int GROUPS=8, PER_GROUP=18;
    private static final double TAU=2*Math.PI;
    private static volatile boolean announced, irisAnnounced;
    private static boolean uploadWarning, irisWarning;
    private static final int IRIS_PER_GROUP=6;
    private static final Pattern MAIN_START=Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{");
    private static final Pattern VERT_INIT=Pattern.compile("\\b_vert_init\\s*\\(\\s*\\)\\s*;");
    private static final String WIND="""
        uniform vec4 neeblocksGroups[8];
        uniform vec4 neeblocksRects[144];
        uniform vec3 neeblocksCamera;
        uniform vec4 neeblocksPhase;
        bool nbInside(vec2 uv, vec4 r) {
            return all(greaterThanEqual(uv,r.xy)) && all(lessThanEqual(uv,r.zw));
        }
        vec2 nbProfile(vec2 uv) {
            for(int g=0;g<8;g++) {
                if(!nbInside(uv,neeblocksGroups[g])) continue;
                for(int i=0;i<18;i++) {
                    vec4 r=neeblocksRects[g*18+i];
                    if(r.z<=fract(r.x) || r.w<=r.y) continue;
                    float mode=floor(r.x);
                    r.x=fract(r.x);
                    if(nbInside(uv,r)) return vec2(mode,clamp((r.w-uv.y)/max(r.w-r.y,0.00001),0.0,1.0));
                }
            }
            return vec2(-1.0,0.0);
        }
        // A falling column makes the adjacent surface corners height 1.
        // Sodium subtracts 0.001 from exposed upper faces (and their matching
        // side tops), so their packed height is ~0.99897. The old clearance
        // envelope left these vertices completely static. Give only this
        // near-full surface band a gentle upward ripple. Actual integral-Y
        // column joints and bottom vertices stay fixed. Upward bias prevents
        // a gap against the foot of the falling column.
        float nbFluidSurfaceOffset(float h, float wave, float amplitude) {
            float room = min(h, 1.0-h);
            float normal = clamp(wave*smoothstep(0.002,0.12,room), -room*0.85, room*0.85);
            float nearTop = smoothstep(0.98, 0.995, h)
                          * (1.0 - smoothstep(0.9994, 0.9999, h));
            float crest = max(0.0, 0.25 * (wave + 2.0 * amplitude));
            return mix(normal, crest, nearTop);
        }
        vec3 nbWind(vec3 p,vec3 local,vec2 uv) {
            vec2 profile=nbProfile(uv);
            float mode=profile.x;
            if(mode<0.0) return p;
            vec3 world=p+neeblocksCamera;
            float localY=fract(local.y);
            if(mode==14.0 || mode==15.0) {
                float phase=mode==14.0?neeblocksPhase.z:neeblocksPhase.w;
                float amplitude=mode==14.0?0.0234375:0.015625;
                float wave=(sin(world.x+phase)-cos(world.z+phase))*amplitude;
                p.y+=nbFluidSurfaceOffset(localY,wave,amplitude);
                return p;
            }
            if(mode==12.0) {
                p.xz+=vec2(sin(world.x+neeblocksPhase.y+world.y),cos(world.z+neeblocksPhase.y+world.y))*0.03125;
                return p;
            }
            float phase=neeblocksPhase.x;
            vec2 wind=vec2(sin(world.x+phase),cos(world.z+phase));
            if(mode==5.0 || mode==6.0) {
                p.xz+=vec2(sin(world.x+phase+world.y),cos(world.z+phase+world.y))*(mode==6.0?0.014:0.038);
                return p;
            }
            float h=smoothstep(0.10,0.90,profile.y);
            if(mode==13.0) {p.xz+=wind*(0.038*smoothstep(0.025,0.40,1.0-localY));return p;}
            if(mode==1.0) h*=0.5;
            else if(mode==2.0 || mode==4.0) h=0.5+h*0.5;
            else if(mode==3.0) h=1.0-h;
            else if(mode==7.0) h=smoothstep(0.0,0.75,localY)*0.55;
            else if(mode==8.0) h=smoothstep(0.0,0.185,localY)*0.42;
            else if(mode==9.0) h=smoothstep(0.0,1.0,profile.y);
            else if(mode==10.0) h=1.0;
            else if(mode==11.0) h=0.5+localY*0.5;
            p.xz+=wind*(0.065*h);
            return p;
        }
        """;
    private static final String FROST_AMOUNT="""
        uniform float neeblocksFrostWeather;
        float nbAmountForCode(uint code) {
            // Direct physical snow cover (leaf code 13) is not weather frost.
            // Only exposed/side leaves (5/6) follow the weather uniform.
            if (code == 13u) return 0.85;
            if (code >= 9u && code <= 12u) return float(code - 8u) * 0.1375;
            float weather = clamp(neeblocksFrostWeather, 0.0, 1.0);
            if (weather <= 0.0) return 0.0;
            if (code == 5u || code == 6u)
                return (code == 6u ? 0.70 : 0.85) * weather;
            if (code >= 1u && code <= 4u) return float(code) * 0.1375 * weather;
            return 0.0;
        }
        """;
    private static final String FROST_VERTEX="""
        flat out uint neeblocksFrostKind;
        uint nbFrostCode() {
            return ((a_Position.x >> 30u) & 3u) | (((a_Position.y >> 30u) & 3u) << 2u);
        }
        """ + FROST_AMOUNT;
    private static final String FROST_FRAGMENT="""
        flat in uint neeblocksFrostKind;
        """ + FROST_AMOUNT + """
        float nbFrostAmount() { return nbAmountForCode(neeblocksFrostKind); }
        float nbLeafAmount() {
            uint code=neeblocksFrostKind;
            return (code==5u || code==6u || code==13u) ? nbFrostAmount() : 0.0;
        }
        vec3 nbSnowMaterial(vec3 rgb) {
            float frost=nbLeafAmount();
            if (frost<=0.0) return rgb;
            float detail=clamp(dot(rgb,vec3(0.2126,0.7152,0.0722)),0.0,1.0);
            return mix(rgb,mix(vec3(0.66,0.70,0.74),vec3(0.98,0.99,1.0),detail),frost);
        }
        vec3 nbSnowTarget(vec3 rgb) {
            float detail=clamp(dot(rgb,vec3(0.299,0.587,0.114)),0.0,1.0);
            return mix(vec3(0.62,0.66,0.70),vec3(0.98,0.99,1.0),detail);
        }
        vec4 nbSnowTint(vec4 c) {
            c.rgb=mix(c.rgb,nbSnowTarget(c.rgb),nbFrostAmount());
            return c;
        }
        vec4 nbSnowSample(sampler2D tex,vec2 uv) { return nbSnowTint(texture(tex,uv)); }
        vec4 nbSnowSample(sampler2D tex,vec2 uv,float bias) { return nbSnowTint(texture(tex,uv,bias)); }
        """;
    // Native Sodium: resolve all 16 material weights on the CPU, then pass
    // the actual floating-point blend through the terrain vertices. In
    // particular, side-exposed leaves (code 6) no longer take a separate
    // per-fragment integer/conditional weather path on older GL drivers.
    // Iris keeps its independent, existing shaderpack adaptation below.
    private static final float[] SODIUM_FROST_WEIGHTS = new float[16];
    static void fillSodiumFrostWeights(float[] weights, float progress) {
        float weather = Math.max(0.0F, Math.min(1.0F, progress));
        for (int code = 0; code < 16; code++) {
            float strength = 0.0F;
            if (code >= 1 && code <= 4) strength = code * 0.1375F * weather;
            else if (code == 5) strength = 0.85F * weather;
            else if (code == 6) strength = 0.70F * weather;
            else if (code == 13) strength = 0.85F;
            else if (code >= 9 && code <= 12) strength = (code - 8) * 0.1375F;
            weights[code] = strength;
        }
    }
    // The chunk worker marks real vanilla liquid vertices with material codes
    // 14 and 15. Source faces use a different sprite than flowing side faces,
    // but all now follow a single continuous surface function.
    private static final String SODIUM_FLUID_VERTEX = """
        vec3 nbSodiumFluid(vec3 p, vec3 local, int code) {
            float h = fract(local.y);
            float phase = code == 14 ? neeblocksPhase.z : neeblocksPhase.w;
            vec2 world = p.xz + neeblocksCamera.xz;
            float amplitude = code == 14 ? 0.0234375 : 0.015625;
            float wave = (sin(world.x + phase) - cos(world.y + phase)) * amplitude;
            p.y += nbFluidSurfaceOffset(h, wave, amplitude);
            return p;
        }
        """;
    // A native material flag is orthogonal to the frost index on a plant.
    // Preserve the original stronger stem/chain motion (profile 5) and
    // subtle attached-vine motion (profile 6), without relying on UVs.
    private static final String SODIUM_CHAIN_VERTEX = """
        vec3 nbSodiumChain(vec3 p, uint mode) {
            vec3 world = p + neeblocksCamera;
            float angle = neeblocksPhase.x + world.y;
            float amount = mode == 2u ? 0.014 : 0.038;
            p.xz += vec2(sin(world.x + angle), cos(world.z + angle)) * amount;
            return p;
        }
        """;
    private static final String SODIUM_FROST_VERTEX = """
        uniform float neeblocksFrostWeights[16];
        out float neeblocksFrostBlend;
        int nbSodiumFrostIndex() {
            return int(((a_Position.x >> 30u) & 3u) | (((a_Position.y >> 30u) & 3u) << 2u));
        }
        """;
    private static final String SODIUM_FROST_FRAGMENT = """
        in float neeblocksFrostBlend;
        vec3 nbSnowTarget(vec3 rgb) {
            float detail=clamp(dot(rgb,vec3(0.299,0.587,0.114)),0.0,1.0);
            return mix(vec3(0.62,0.66,0.70),vec3(0.98,0.99,1.0),detail);
        }
        """;
    public static String patch(ResourceLocation id,String source) {
        if(source==null || !id.getNamespace().equals("sodium") || !source.contains(MAIN)) return source;
        if(id.getPath().equals("blocks/block_layer_opaque.fsh")) {
            String anchor="vec4 color = texture(u_BlockTex, v_TexCoord, lodBias);";
            if(!source.contains(anchor)||source.contains("neeblocksFrost")) return source;
            // Frost replaces material tint after ordinary biome color modulation,
            // not the light map or fog. This keeps green leaf tint out of the snow.
            String apply = "color *= v_Color;";
            if(!source.contains(apply)) return source;
            return source.replace(MAIN,SODIUM_FROST_FRAGMENT+"\n"+MAIN)
                    .replace(anchor,anchor+"\n    vec3 neeblocksSnowRgb = nbSnowTarget(color.rgb);")
                    .replace(apply,apply+"\n    float nbShade = max(max(v_Color.r,v_Color.g),v_Color.b);"
                            +"\n    color.rgb = mix(color.rgb,neeblocksSnowRgb * nbShade,clamp(neeblocksFrostBlend,0.0,1.0));");
        }
        if(!id.getPath().equals("blocks/block_layer_opaque.vsh") || !source.contains(POSITION)
                || source.contains("neeblocksGroups")) return source;
        String result=source.replace(MAIN,WIND+"\n"+SODIUM_FLUID_VERTEX+"\n"+SODIUM_CHAIN_VERTEX+"\n"+SODIUM_FROST_VERTEX+"\n"+MAIN).replace(POSITION,POSITION
                +"\n    int nbCode = nbSodiumFrostIndex();"
                +"\n    uint nbChain = (_material_params >> 6u) & 3u;"
                +"\n    _material_params &= ~192u;"
                +"\n    neeblocksFrostBlend = neeblocksFrostWeights[nbCode];"
                +"\n    if (nbCode == 14 || nbCode == 15) position = nbSodiumFluid(position, _vert_position, nbCode);"
                +"\n    else if (nbChain == 1u || nbChain == 2u) position = nbSodiumChain(position, nbChain);"
                +"\n    else position = nbWind(position, _vert_position, _vert_tex_diffuse_coord + _vert_tex_diffuse_coord_bias * u_TexCoordShrink);");
        announced=true;
        return result;
    }
    /** Supplement missing foliage when the pack implements its own wind. */
    private static boolean irisSupplement(ResourceLocation id) {
        String p=id.getPath();
        if (!p.startsWith("block/")) return false;
        p=p.substring(6);
        return p.startsWith("big_dripleaf") || p.startsWith("small_dripleaf")
                || p.startsWith("pitcher_crop") || p.startsWith("pink_petals")
                || p.startsWith("cave_vines") || p.equals("sugar_cane") || p.equals("sea_pickle")
                || p.equals("azalea_side") || p.equals("azalea_top") || p.equals("azalea_plant")
                || p.equals("flowering_azalea_side") || p.equals("flowering_azalea_top")
                || p.equals("kelp") || p.equals("kelp_plant") || p.equals("seagrass")
                || p.startsWith("tall_seagrass") || p.equals("hanging_roots")
                || p.equals("spore_blossom") || p.equals("mangrove_propagule");
    }
    private static final Pattern PACK_WIND=Pattern.compile("(?i)\\b(?:[a-z0-9_]*(?:wave|waving|wind)[a-z0-9_]*)\\s*\\(");
    private static final Pattern TERRAIN_SAMPLER=Pattern.compile("\\buniform\\s+(?:(?:lowp|mediump|highp)\\s+)?sampler2D\\s+((?:iris_)?(?:gtexture|tex|texture|Texture))\\s*;");
    /** After Iris' AST transformation, before GL compilation. No pack-name allowlist. */
    public static Map<Object,String> patchIris(Map<Object,String> original) {
        if(original==null) return original;
        Object vk=null,fk=null; boolean intermediate=false;
        for(var e:original.entrySet()) if(e.getKey() instanceof Enum<?> type && e.getValue()!=null) {
            switch(type.name()) {
                case "VERTEX" -> vk=e.getKey();
                case "FRAGMENT" -> fk=e.getKey();
                case "GEOMETRY", "TESS_CONTROL", "TESS_EVAL", "TESS_EVALUATION" -> intermediate=true;
            }
        }
        if(vk==null) return original;
        String v=original.get(vk), wind=irisVertex(v);
        Map<Object,String> result=new LinkedHashMap<>(original);
        if(fk!=null && !intermediate) {
            String f=original.get(fk), frostF=irisFragment(f);
            String frostV=irisFrostVertex(wind);
            if(frostF!=f && frostV!=wind && validateIrisShader(frostV,GL20.GL_VERTEX_SHADER)
                    && validateIrisShader(frostF,GL20.GL_FRAGMENT_SHADER)) {
                result.put(vk,frostV); result.put(fk,frostF); irisAnnounced=true; return result;
            }
        }
        if(v==wind || !validateIrisShader(wind,GL20.GL_VERTEX_SHADER)) return original;
        result.put(vk,wind); irisAnnounced=true; return result;
    }
    static String irisVertex(String source) {
        if (source==null || source.contains("neeblocksIrisGroups") || source.contains("neeblocksGroups")
                || !source.contains("getVertexPosition") || !source.contains("_vert_position")
                || !source.contains("_vert_tex_diffuse_coord") || !source.contains("u_TexCoordShrink")) return source;
        var main=MAIN_START.matcher(source);
        if (!main.find()) return source;
        int mainStart=main.start(), mainEnd=main.end();
        var init=VERT_INIT.matcher(source);
        if (!init.find(mainEnd) || init.start()-mainEnd>512) return source;
        boolean supplement=PACK_WIND.matcher(source).find();
        String helper=supplement?WIND.replace("neeblocksGroups","neeblocksIrisGroups")
                .replace("neeblocksRects[144]","neeblocksRects[48]")
                .replace("i<18","i<6").replace("g*18+i","g*6+i")
                .replace("neeblocksRects","neeblocksIrisRects")
                .replace("neeblocksCamera","neeblocksIrisCamera").replace("neeblocksPhase","neeblocksIrisPhase")
                .replace("nbInside","neeblocksIrisInside").replace("nbProfile","neeblocksIrisProfile")
                .replace("nbWind","neeblocksIrisWind"):WIND;
        String apply="\n    vec3 neeblocksIrisPosition = getVertexPosition().xyz;\n"
                +"    _vert_position += "+(supplement?"neeblocksIrisWind":"nbWind")+"(neeblocksIrisPosition, _vert_position, "
                +"_vert_tex_diffuse_coord + _vert_tex_diffuse_coord_bias * u_TexCoordShrink) - neeblocksIrisPosition;\n";
        return source.substring(0,mainStart)+"\n"+helper+"\n"+source.substring(mainStart,init.end())
                +apply+source.substring(init.end());
    }
    private static String irisFrostVertex(String source) {
        if(!source.contains("a_Position") || !source.contains("_vert_color") || source.contains("neeblocksFrost")) return source;
        var main=MAIN_START.matcher(source); if(!main.find()) return source;
        var init=VERT_INIT.matcher(source); if(!init.find(main.end()) || init.start()-main.end()>512) return source;
        return source.substring(0,main.start())+FROST_VERTEX+"\n"+source.substring(main.start(),init.end())
                +"\n    neeblocksFrostKind = nbFrostCode();\n    _vert_color.rgb = mix(_vert_color.rgb, vec3(max(max(_vert_color.r,_vert_color.g),_vert_color.b)),nbAmountForCode(neeblocksFrostKind));\n"+source.substring(init.end());
    }
    private static final Pattern MATERIAL_LIGHTING = Pattern.compile("\\bDoLighting\\s*\\(\\s*color\\s*,");
    private static String irisFragment(String source) {
        if(source==null || source.contains("neeblocksFrost")) return source;
        var main=MAIN_START.matcher(source); if(!main.find()) return source;
        var sampler=TERRAIN_SAMPLER.matcher(source);
        String body=source.substring(main.start()); boolean changed=false;
        while(sampler.find()) {
            Pattern call=Pattern.compile("\\b(?:texture|texture2D)\\s*\\(\\s*"+Pattern.quote(sampler.group(1))+"\\s*,");
            var matcher=call.matcher(body);
            if(matcher.find()) { body=matcher.replaceAll("nbSnowSample("+sampler.group(1)+","); changed=true; }
        }
        var lighting = MATERIAL_LIGHTING.matcher(body);
        String helper = FROST_FRAGMENT;
        if (lighting.find()) {
            // These packs apply their own foliage tint/material rules AFTER sampling
            // the atlas. Frost those leaves once, immediately before lighting.
            body = body.substring(0,lighting.start()) + "color.rgb = nbSnowMaterial(color.rgb);\n    " + body.substring(lighting.start());
            helper = helper.replace("nbSnowTarget(c.rgb),nbFrostAmount());", "nbSnowTarget(c.rgb),max(0.0,nbFrostAmount()-nbLeafAmount()));");
            changed = true;
        }
        return changed?source.substring(0,main.start())+helper+"\n"+body:source;
    }
    /** The returned source is already final GLSL (Iris passes it straight to
     * GlShader). Compile a disposable probe so a rejected patch leaves the
     * shaderpack's original program available instead of crashing the game. */
    private static boolean validateIrisShader(String source,int type) {
        if (!RenderSystem.isOnRenderThread()) return false;
        int shader=0;
        try {
            shader=GL20.glCreateShader(type);
            if (shader==0) return false;
            GL20.glShaderSource(shader,source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS)!=0) return true;
            if (!irisWarning) { irisWarning=true; NeeblocksMod.LOGGER.warn("[Neeblocks] Iris terrain adaptation skipped: {}",GL20.glGetShaderInfoLog(shader)); }
        } catch (RuntimeException | LinkageError error) {
            if (!irisWarning) { irisWarning=true; NeeblocksMod.LOGGER.warn("[Neeblocks] Iris terrain shader probe unavailable",error); }
        } finally { if (shader!=0) GL20.glDeleteShader(shader); }
        return false;
    }
    private record Rect(float u0,float v0,float u1,float v1,int mode) {}
    private static void addRect(List<Rect> rects, Minecraft mc,ResourceLocation id,int mode) {
        TextureAtlasSprite s=mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(id);
        if(s!=null && id.equals(s.contents().name()) && s.getU1()>s.getU0() && s.getV1()>s.getV0())
            rects.add(new Rect(s.getU0(),s.getV0(),s.getU1(),s.getV1(),mode));
    }
    private static void partition(List<Rect> rects,int start,int groups,int perGroup,float[] boxes,float[] packed) {
        float x0=2,y0=2,x1=-1,y1=-1;
        for(Rect r:rects){x0=Math.min(x0,r.u0);y0=Math.min(y0,r.v0);x1=Math.max(x1,r.u1);y1=Math.max(y1,r.v1);}
        if(groups==1){
            int b=start*4;boxes[b]=x0;boxes[b+1]=y0;boxes[b+2]=x1;boxes[b+3]=y1;
            for(int i=0;i<perGroup;i++){
                int p=(start*perGroup+i)*4;
                if(i>=rects.size()){packed[p]=2;packed[p+1]=2;packed[p+2]=-1;packed[p+3]=-1;continue;}
                Rect r=rects.get(i);packed[p]=r.u0+r.mode;packed[p+1]=r.v0;packed[p+2]=r.u1;packed[p+3]=r.v1;
            }
            return;
        }
        List<Rect> sorted=new ArrayList<>(rects);
        sorted.sort(x1-x0>=y1-y0?Comparator.comparingDouble(r->r.u0+r.u1):Comparator.comparingDouble(r->r.v0+r.v1));
        int half=groups/2, mid=sorted.size()/2;
        partition(sorted.subList(0,mid),start,half,perGroup,boxes,packed);
        partition(sorted.subList(mid,sorted.size()),start+half,half,perGroup,boxes,packed);
    }
    private static long cacheTick=Long.MIN_VALUE;
    private static Object cacheLevel;
    private static final float[] BOXES=new float[GROUPS*4], RECTS=new float[GROUPS*PER_GROUP*4];
    private static final float[] IRIS_BOXES=new float[GROUPS*4], IRIS_RECTS=new float[GROUPS*IRIS_PER_GROUP*4];
    private static void updateAtlas(Minecraft mc) {
        long tick=mc.level.getGameTime();if(cacheLevel==mc.level&&cacheTick==tick)return;
        List<Rect> list=new ArrayList<>();
        for(var e:WavingPlantAtlas.profiles().entrySet()){
            addRect(list,mc,e.getKey(),e.getValue());
        }
        for(String s:List.of("water_still","water_flow","water_overlay"))
            addRect(list,mc,ResourceLocation.withDefaultNamespace("block/"+s),14);
        for(String s:List.of("lava_still","lava_flow"))
            addRect(list,mc,ResourceLocation.withDefaultNamespace("block/"+s),15);
        if(list.size()>GROUPS*PER_GROUP)throw new IllegalStateException("Too many wind sprites");
        partition(list,0,GROUPS,PER_GROUP,BOXES,RECTS);
        List<Rect> iris=new ArrayList<>();
        for(var e:WavingPlantAtlas.profiles().entrySet()) if (irisSupplement(e.getKey())) addRect(iris,mc,e.getKey(),e.getValue());
        if (iris.size()>GROUPS*IRIS_PER_GROUP) throw new IllegalStateException("Too many Iris wind sprites");
        partition(iris,0,GROUPS,IRIS_PER_GROUP,IRIS_BOXES,IRIS_RECTS);
        cacheLevel=mc.level;cacheTick=tick;
    }
    private static float phase(long millis,int cycles){return (float)((millis%60000L)/60000.0*cycles*TAU%TAU);}
    public static void upload() {
        if(!announced && !irisAnnounced)return;
        Minecraft mc=Minecraft.getInstance();if(mc.level==null)return;
        try {
            int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);if(program==0)return;
            int frost=GL20.glGetUniformLocation(program,"neeblocksFrostWeather");
            int nativeFrost=GL20.glGetUniformLocation(program,"neeblocksFrostWeights[0]");
            if (frost>=0 || nativeFrost>=0) {
                float progress = WavingWaterShader.frostProgress();
                if (frost>=0) GL20.glUniform1f(frost,progress);
                if (nativeFrost>=0) {
                    fillSodiumFrostWeights(SODIUM_FROST_WEIGHTS,progress);
                    GL20.glUniform1fv(nativeFrost,SODIUM_FROST_WEIGHTS);
                }
            }
            int groups=GL20.glGetUniformLocation(program,"neeblocksGroups[0]");
            boolean iris=groups<0;
            if (iris) groups=GL20.glGetUniformLocation(program,"neeblocksIrisGroups[0]");
            if(groups<0)return;
            String prefix=iris?"neeblocksIris":"neeblocks";
            int rects=GL20.glGetUniformLocation(program,prefix+"Rects[0]");
            int camera=GL20.glGetUniformLocation(program,prefix+"Camera");
            int time=GL20.glGetUniformLocation(program,prefix+"Phase");
            if(rects<0||camera<0||time<0)return;
            updateAtlas(mc);
            GL20.glUniform4fv(groups,iris?IRIS_BOXES:BOXES);GL20.glUniform4fv(rects,iris?IRIS_RECTS:RECTS);
            Vec3 p=mc.gameRenderer.getMainCamera().getPosition();
            GL20.glUniform3f(camera,(float)Math.IEEEremainder(p.x,TAU),(float)Math.IEEEremainder(p.y,TAU),(float)Math.IEEEremainder(p.z,TAU));
            long millis=net.minecraft.Util.getMillis();
            GL20.glUniform4f(time,phase(millis,20),phase(millis,32),phase(millis,48),phase(millis,24));
        }catch(RuntimeException|LinkageError e){if(!uploadWarning){uploadWarning=true;NeeblocksMod.LOGGER.warn("[Neeblocks] Sodium wind uniforms unavailable",e);}}
    }
}
