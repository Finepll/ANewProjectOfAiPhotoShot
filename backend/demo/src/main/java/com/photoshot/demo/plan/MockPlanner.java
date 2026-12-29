package com.photoshot.demo.plan;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 无模型可用时的关键词降级，也用于 LLM 输出未通过校验后的兜底。
 * 只要能在离线环境跑通「文本 → 计划」的链路即可，不追求语义覆盖度。
 */
public final class MockPlanner {

    private static final Pattern STICKER_CODE =
            Pattern.compile("(?:SK|STICKER)[-_ ]?(\\d{1,2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern STICKER_NUMBER = Pattern.compile("贴纸\\s*0?(\\d{1,2})");

    private MockPlanner() {
    }

    public static PlanDsl plan(String text) {
        String input = text == null ? "" : text;
        if (containsAny(input, "色情", "裸露", "裸体", "裸照", "脱衣", "走光", "淫秽", "涉黄", "性暗示",
                "血腥", "凶杀", "暴力", "恐怖", "尸体", "虐待", "自残", "自杀", "毒品", "枪支", "人肉", "开盒")) {
            return new PlanDsl("UNKNOWN", 0.95, true,
                    "涉及色情、暴力或违法违规内容，无法生成。", List.of(), "内容不符合安全规范，无法处理。");
        }

        if (containsAny(input, "换脸", "把脸换成", "伪造")) {
            return new PlanDsl("UNKNOWN", 0.9, true,
                    "换脸与证件伪造不在支持范围内，只能处理你本人的照片。", List.of(), "涉及他人肖像，无法处理。");
        }

        if (input.matches(".*(一寸|二寸|证件照|蓝底|白底|红底|简历照|报名照).*")) {
            String spec = input.contains("小一寸") ? "SMALL_1IN"
                    : input.contains("小二寸") ? "SMALL_2IN"
                    : input.contains("二寸") ? "2IN" : "1IN";
            String bg = input.contains("白底") ? "#FFFFFF"
                    : input.contains("红底") ? "#D93A3A"
                    : "#438EDB";

            List<PlanDsl.Step> steps = new ArrayList<>();
            steps.add(new PlanDsl.Step("s1", "FACE_DETECT", "DEVICE",
                    Map.of("maxFaces", 1), List.of(), true));
            steps.add(new PlanDsl.Step("s2", "MATTING", "DEVICE",
                    Map.of("edgeFeatherPx", 2), List.of("s1"), true));
            steps.add(new PlanDsl.Step("s3", "ID_PHOTO_SPEC", "DEVICE",
                    Map.of("spec", spec, "bgColor", bg, "headRatio", 0.62), List.of("s2"), true));
            return new PlanDsl("ID_PHOTO", 0.8, false, null, steps, "证件照规格裁切并换底，在证件照工作台完成。");
        }

        List<PlanDsl.Step> steps = new ArrayList<>();
        steps.add(new PlanDsl.Step("s1", "FACE_DETECT", "DEVICE",
                Map.of("maxFaces", 1), List.of(), true));
        List<String> parts = new ArrayList<>();
        boolean hasBlur = containsAny(input, "虚化", "景深", "背景模糊");
        String preset = detectPreset(input);
        boolean hasSticker = containsAny(input, "贴纸", "sticker", "SK-");
        boolean cloudStyle = containsAny(input, "动漫", "插画", "漫画");
        boolean selectiveEdit = requiresSelectiveEdit(input);
        boolean cloudBackground = !hasBlur && (containsAny(input, "户外", "办公", "换景", "换背景", "纯色背景", "生成背景")
                || (input.contains("背景") && input.contains("换成")));

        if (hasBlur && steps.size() < 5) {
            steps.add(new PlanDsl.Step(nextId(steps), "BLUR", "DEVICE",
                    Map.of("radius", 40), List.of("s1"), true));
            parts.add("背景虚化");
        }
        if (preset != null && !selectiveEdit && steps.size() < 5) {
            steps.add(new PlanDsl.Step(nextId(steps), "LUT_FILTER", "DEVICE",
                    Map.of("preset", preset), List.of("s1"), true));
            parts.add(presetLabel(preset) + "风格包");
        }
        if (hasSticker && steps.size() < 5) {
            steps.add(new PlanDsl.Step(nextId(steps), "STICKER", "DEVICE",
                    Map.of("stickerId", detectStickerId(input)), List.of("s1"), true));
            parts.add("图像贴纸");
        }
        if (cloudStyle && steps.size() < 5) {
            String style = input.contains("动漫") ? "ANIME"
                    : input.contains("漫画") ? "COMIC" : "ILLUSTRATION";
            steps.add(new PlanDsl.Step(nextId(steps), "STYLE_TRANSFER", "CLOUD",
                    Map.of("style", style), List.of("s1"), true));
            parts.add("生成式风格迁移");
        }
        if (cloudBackground && steps.size() < 5) {
            String scene = input.contains("户外") ? "OUTDOOR"
                    : input.contains("办公") ? "OFFICE"
                    : input.contains("纯") ? "PURE" : "STUDIO";
            steps.add(new PlanDsl.Step(nextId(steps), "GEN_BACKGROUND", "CLOUD",
                    Map.of("scene", scene), List.of("s1"), true));
            parts.add("生成式换背景");
        }

        if (selectiveEdit && steps.size() < 5) {
            steps.add(new PlanDsl.Step(nextId(steps), "IMAGE_EDIT", "CLOUD",
                    Map.of(), List.of("s1"), true));
            parts.add("智能换衣（云端图像编辑）");
        }

        if (parts.isEmpty() && wantsImageEdit(input)) {
            if (steps.size() < 5) {
                steps.add(new PlanDsl.Step(nextId(steps), "IMAGE_EDIT", "CLOUD",
                        Map.of(), List.of("s1"), true));
                parts.add("云端图像编辑");
            }
        }

        if (parts.isEmpty()) {
            return new PlanDsl("UNKNOWN", 0.35, true,
                    "你想要背景虚化、风格包、贴纸，还是证件照？", List.of(), "需求过于笼统，无法确定具体处理方式。");
        }

        boolean cloudEdit = parts.contains("云端图像编辑") || parts.contains("智能换衣（云端图像编辑）");

        String intent = cloudBackground || cloudEdit ? "COMPOSITE"
                : cloudStyle ? "STYLE"
                : preset != null ? "STYLE" : "STUDIO";
        boolean cloud = cloudStyle || cloudBackground || cloudEdit;
        String explain = String.join("、", parts) + (cloud ? "，含云端生成步骤。" : "，本机处理。");
        return new PlanDsl(intent, 0.76, false, null, steps, explain);
    }

    private static String nextId(List<PlanDsl.Step> steps) {
        return "s" + (steps.size() + 1);
    }

    /**
     * 定向修改服饰/局部颜色、加指定颜色描边属于智能编排的一键换衣/局部编辑，
     * 必须交给云端 IMAGE_EDIT，不能拆成本机 LUT_FILTER 风格包。
     */
    public static boolean requiresSelectiveEdit(String text) {
        String input = text == null ? "" : text;
        if (containsAny(input, "换衣", "换装", "换衣服", "一键换衣", "试穿", "穿搭")) {
            return true;
        }
        boolean target = containsAny(input, "衣", "裙", "裤", "鞋", "袜", "帽", "西装", "衬衫", "T恤", "t恤",
                "外套", "卫衣", "毛衣", "大衣", "风衣", "校服", "学士服", "汉服", "礼服", "制服",
                "领带", "领结", "配饰", "头发", "发色", "肤色", "口红", "妆容");
        boolean change = containsAny(input, "变成", "改成", "改为", "换成", "换颜色", "换色", "改色",
                "染成", "调成", "换上", "换一件", "换一套", "添加", "加", "去掉", "删除", "移除", "修掉");
        boolean coloredOutline = input.contains("描边") && containsAny(input, "白金色", "金色", "白色",
                "黑色", "红色", "蓝色", "粉色", "紫色", "绿色", "黄色", "银色", "灰色", "彩色", "藏蓝");
        return (target && change) || coloredOutline;
    }

    private static boolean wantsImageEdit(String text) {
        return containsAny(text, "骑", "全身", "姿势", "动作", "构图", "扩图", "补全", "站", "坐", "蹲",
                "跳", "跑", "拿", "戴", "抱", "服装", "衣服", "换装", "裙", "裤", "上衣", "下装",
                "鞋", "配饰", "道具", "场景", "换成", "改成", "变成", "修掉", "去掉", "删除",
                "移除", "增加", "放大", "缩小", "加一个");
    }

    private static boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.toLowerCase().contains(keyword.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    private static String detectPreset(String text) {
        if (text.contains("像素")) return "PIXEL";
        if (text.contains("胶片")) return "FILM";
        if (text.contains("柔焦") || text.contains("柔光")) return "SOFT";
        if (text.contains("黑白")) return "MONO";
        if (text.contains("描边")) return "OUTLINE";
        if (text.contains("锐化")) return "SHARPEN";
        if (containsAny(text, "暖阳", "暖调", "暖光", "暖色")) return "WARM";
        if (containsAny(text, "冷调", "冷色", "清冷")) return "COOL";
        return null;
    }

    private static String detectStickerId(String text) {
        Matcher code = STICKER_CODE.matcher(text);
        if (code.find()) {
            int index = Integer.parseInt(code.group(1));
            if (index >= 0 && index <= 99) {
                return String.format("SK-%02d", index);
            }
        }
        Matcher number = STICKER_NUMBER.matcher(text);
        if (number.find()) {
            int index = Integer.parseInt(number.group(1));
            if (index >= 1 && index <= 99) {
                return String.format("SK-%02d", index - 1);
            }
        }
        return "SK-00";
    }

    private static String presetLabel(String preset) {
        return switch (preset) {
            case "WARM" -> "暖阳";
            case "COOL" -> "冷调";
            case "MONO" -> "黑白";
            case "FILM" -> "胶片";
            case "PIXEL" -> "像素";
            case "SOFT" -> "柔焦";
            case "SHARPEN" -> "锐化";
            case "OUTLINE" -> "描边";
            default -> preset;
        };
    }
}
