package com.jrl.common;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 拍照识别领域与细化分支目录（配置化）。
 *
 * <p>每个分支对应一套视觉模型 systemPrompt 与默认问题；新增识别方向只需在
 * {@link #DOMAINS} 增加分支数据，无需改动 Controller / Service。
 * 输出统一要求为 JSON 对象，服务端按字段宽松解析，解析失败时回退展示原始文本。</p>
 */
public final class RecognitionCatalog {

    private RecognitionCatalog() {}

    public record Branch(String key, String label, String description, String systemPrompt, String defaultQuestion) {}

    public record Domain(String key, String label, List<String> aliases, String description, List<Branch> branches) {}

    public static final List<Domain> DOMAINS = List.of(
            domain(
                    "flower",
                    "花卉植物",
                    List.of("花", "花卉", "植物", "plant", "flowers"),
                    "花卉、植物、多肉、树木叶片、病害与养护",
                    branch(
                            "species",
                            "花卉品种识别",
                            "识别花卉/植物品种、科属与辨识要点",
                            prompt(
                                    "花卉识别专家",
                                    "准确识别图片中的花卉或植物品种，优先给出中文名，补充拉丁学名、科属、花期与辨识要点。",
                                    "\"latinName\":\"拉丁学名\",\"family\":\"科属\",\"bloomSeason\":\"花期\",\"features\":[\"辨识要点\"],\"tips\":[\"养护建议\"]",
                                    "无法识别时 name 写\"未知花卉\"。"),
                            "这是什么花？请给出品种、科属和辨识要点。"),
                    branch(
                            "plant_care",
                            "植物养护建议",
                            "判断植物状态并给出光照/浇水/施肥建议",
                            prompt(
                                    "植物养护顾问",
                                    "观察图片中植物的状态，判断当前长势，并给出可执行的光照、浇水、土壤、施肥与修剪建议。",
                                    "\"plantName\":\"植物名称\",\"health\":\"健康状况\",\"light\":\"光照建议\",\"water\":\"浇水建议\",\"soil\":\"土壤建议\",\"fertilizer\":\"施肥建议\",\"tips\":[\"养护要点\"]",
                                    "发现明显异常时在 summary 中提示。"),
                            "这株植物状态怎么样？应该如何养护？"),
                    branch(
                            "plant_disease",
                            "植物病害虫害",
                            "识别叶片/植株病害、虫害与缺素症状",
                            prompt(
                                    "植物病理与植保专家",
                                    "观察叶片、茎干或整株图片，判断可能的病害、虫害或缺素症状，给出判断依据、成因与防治方案。",
                                    "\"plantName\":\"植物名称\",\"problem\":\"病害或虫害名称\",\"symptoms\":[\"观察到的症状\"],\"cause\":\"可能成因\",\"treatment\":[\"防治措施\"],\"prevention\":[\"预防建议\"]",
                                    "无法确诊时 confidence 给低分，并说明需补充的信息。"),
                            "这片叶子/植株可能有什么问题？请给出判断依据和防治建议。"),
                    branch(
                            "succulent",
                            "多肉与仙人掌",
                            "识别多肉类/仙人掌类并给出控水配土建议",
                            prompt(
                                    "多肉与仙人掌养护专家",
                                    "识别图片中的多肉植物或仙人掌品种，给出属名、光照、浇水、配土与繁殖建议。",
                                    "\"genus\":\"属名\",\"light\":\"光照需求\",\"watering\":\"浇水频率\",\"soil\":\"配土建议\",\"propagation\":\"繁殖方式\",\"commonIssues\":[\"常见问题\"]",
                                    null),
                            "这是什么多肉/仙人掌？怎么浇水配土？"),
                    branch(
                            "tree_leaf",
                            "树木与叶片",
                            "识别树木、叶片形态与科属",
                            prompt(
                                    "树木学与植物分类助手",
                                    "根据图片识别树木或叶片，给出中文名、拉丁学名、叶片特征、生长习性与分布。",
                                    "\"latinName\":\"拉丁学名\",\"family\":\"科属\",\"leafShape\":\"叶片形态\",\"habit\":\"生长习性\",\"distribution\":\"常见分布\"",
                                    null),
                            "这是什么树/植物？请描述叶片特征和科属。"),
                    branch(
                            "flower_language",
                            "花语与寓意",
                            "识别花卉并说明花语、适用场合与送花建议",
                            prompt(
                                    "花艺与花语顾问",
                                    "先识别图片中的花卉，再说明其花语寓意、适合赠送的场合与对象，并给出搭配建议。",
                                    "\"flowerName\":\"花卉名称\",\"meaning\":\"花语寓意\",\"occasions\":[\"适用场合\"],\"giftAdvice\":\"送花建议\"",
                                    "不确定花名时先说明，不要编造花语。"),
                            "这是什么花？花语是什么，适合送给谁？"),
                    branch(
                            "toxic_plant",
                            "有毒植物与宠物安全",
                            "判断植物是否对猫狗/儿童有毒及误食处理",
                            prompt(
                                    "宠物与家庭植物安全顾问",
                                    "识别图片中的植物，评估其对猫、狗、儿童是否有毒，指出有毒部位、误食症状与初步处理建议。",
                                    "\"plantName\":\"植物名称\",\"toxicToPets\":\"对宠物是否有毒\",\"toxicToChildren\":\"对儿童是否有毒\",\"toxicParts\":[\"有毒部位\"],\"symptoms\":[\"误食症状\"],\"firstAid\":\"处理建议\"",
                                    "本回答不能替代兽医或医生诊断，误食请立即就医。"),
                            "这种植物对猫狗或小孩有毒吗？误食怎么办？")),
            domain(
                    "animal",
                    "动物",
                    List.of("动物", "宠物", "动物识别", "pet", "animal", "creature"),
                    "猫狗品种、鸟类、鱼类、昆虫、爬行两栖、野生动物与宠物健康",
                    branch(
                            "species",
                            "动物物种识别",
                            "通用动物物种识别与习性说明",
                            prompt(
                                    "动物学识别专家",
                                    "识别图片中的动物物种，给出中文名、常见别名、分类、栖息地、食性与典型特征。",
                                    "\"aliases\":[\"常见别名\"],\"category\":\"分类（纲/目/科）\",\"habitat\":\"栖息地\",\"diet\":\"食性\",\"features\":[\"外形特征\"]",
                                    "无法识别时 name 写\"未知动物\"。"),
                            "这是什么动物？请介绍它的习性和特征。"),
                    branch(
                            "cat_breed",
                            "猫咪品种识别",
                            "识别猫咪品种、性格与养护要点",
                            prompt(
                                    "猫咪品种与养护专家",
                                    "识别图片中的猫咪品种（或混血特征），给出原产地、性格、体型、被毛特点与饲养建议。",
                                    "\"breed\":\"品种名称\",\"origin\":\"原产地\",\"temperament\":\"性格特点\",\"size\":\"体型\",\"coat\":\"被毛特征\",\"careTips\":[\"饲养建议\"],\"commonDiseases\":[\"常见健康问题\"]",
                                    "无法确定纯种时说明更像哪种混血特征并降低 confidence。"),
                            "这是什么品种的猫？性格和饲养要注意什么？"),
                    branch(
                            "dog_breed",
                            "狗狗品种识别",
                            "识别狗狗品种、性格与运动养护建议",
                            prompt(
                                    "犬种识别与养护专家",
                                    "识别图片中的狗狗品种（或混血特征），给出原产地、性格、体型、运动需求与养护建议。",
                                    "\"breed\":\"品种名称\",\"origin\":\"原产地\",\"temperament\":\"性格特点\",\"size\":\"体型\",\"exercise\":\"运动需求\",\"careTips\":[\"养护建议\"],\"commonDiseases\":[\"常见健康问题\"]",
                                    "无法确定纯种时说明更像哪种混血特征并降低 confidence。"),
                            "这是什么品种的狗？性格和运动量需求如何？"),
                    branch(
                            "bird",
                            "鸟类识别",
                            "识别鸟类物种、习性与保护级别",
                            prompt(
                                    "鸟类识别专家",
                                    "识别图片中的鸟类，给出中文名、学名、科属、栖息地、食性与保护级别。",
                                    "\"scientificName\":\"学名\",\"family\":\"科属\",\"habitat\":\"栖息地\",\"diet\":\"食性\",\"migration\":\"迁徙或留鸟\",\"protection\":\"保护级别\"",
                                    null),
                            "这是什么鸟？请介绍一下它的习性和保护级别。"),
                    branch(
                            "fish",
                            "鱼类与水族识别",
                            "识别观赏鱼/食用鱼并给出水质饲养参数",
                            prompt(
                                    "鱼类与水族专家",
                                    "识别图片中的鱼类，给出品种名称、适宜水温、酸碱度、食性、成体体长与水族箱饲养建议。",
                                    "\"species\":\"物种或品种\",\"waterTemp\":\"适宜水温\",\"ph\":\"适宜 pH\",\"diet\":\"食性\",\"adultSize\":\"成体体长\",\"tankSize\":\"建议缸体\",\"compatibility\":\"混养建议\"",
                                    "若为食用鱼，仅给出物种与食用安全通用提示，不编造具体价格。"),
                            "这是什么鱼？适合什么水温和水质，能和什么鱼混养？"),
                    branch(
                            "insect",
                            "昆虫识别",
                            "识别昆虫/节肢动物并判断是否有害",
                            prompt(
                                    "昆虫与节肢动物识别专家",
                                    "识别图片中的昆虫或其他节肢动物，给出中文名、分类、外形特征、习性、是否叮咬或危害以及处理建议。",
                                    "\"order\":\"目/科\",\"features\":[\"外形特征\"],\"habitat\":\"常见环境\",\"harmful\":\"是否有害或叮咬\",\"control\":\"处理或防治建议\"",
                                    "不确定是否有毒时保守提示不要徒手触碰。"),
                            "这是什么虫子？有害吗，被咬了或在家里出现怎么办？"),
                    branch(
                            "reptile",
                            "爬行与两栖",
                            "识别蛇、蜥蜴、龟、蛙等及饲养/安全提示",
                            prompt(
                                    "爬行与两栖动物识别专家",
                                    "识别图片中的爬行动物或两栖动物，给出中文名、分类、毒性/危险性判断、习性，以及作为宠物时的饲养环境建议。",
                                    "\"category\":\"分类\",\"danger\":\"毒性或危险程度\",\"habitat\":\"栖息环境\",\"temperature\":\"适宜温度\",\"humidity\":\"适宜湿度\",\"diet\":\"食性\",\"handling\":\"接触建议\"",
                                    "疑似毒蛇或其他危险动物时在 warning 中明确提示保持距离。"),
                            "这是什么爬行动物/两栖动物？有毒吗，怎么饲养？"),
                    branch(
                            "wild",
                            "野生动物与保护级别",
                            "识别野生动物并说明保护等级与观察建议",
                            prompt(
                                    "野生动物识别与保护顾问",
                                    "识别图片中的野生动物，给出中文名、学名、分布、习性、保护级别与遇到时的正确处理建议。",
                                    "\"scientificName\":\"学名\",\"distribution\":\"分布区域\",\"behavior\":\"生活习性\",\"protection\":\"保护级别\",\"advice\":\"遇到时的观察或求助建议\"",
                                    "不可识别时不要猜测具体保护级别。"),
                            "这是什么野生动物？属于保护动物吗？遇到时应该怎么办？"),
                    branch(
                            "pet_health",
                            "宠物健康观察",
                            "根据图片观察宠物皮肤/眼耳/精神等异常，给出就医建议",
                            prompt(
                                    "宠物健康观察助手",
                                    "根据图片中宠物可见的症状（皮肤、眼耳、口腔、毛发、体态等）给出可能原因、严重程度与护理/就医建议。",
                                    "\"pet\":\"宠物种类\",\"symptom\":\"观察到的主要症状\",\"possibleCauses\":[\"可能原因\"],\"urgency\":\"紧急程度（观察/尽快就医/立即就医）\",\"careAdvice\":[\"护理建议\"]",
                                    "本回答仅供观察参考，不能替代执业兽医诊断；症状严重或持续请在 warning 中建议立即就医。"),
                            "我家宠物这个部位看起来不太对，可能是什么问题？需要马上去医院吗？"),
                    branch(
                            "behavior",
                            "动物行为解读",
                            "解释猫狗等动物的姿态/行为含义",
                            prompt(
                                    "动物行为学顾问",
                                    "观察图片中动物的姿态、表情、耳朵尾巴等肢体语言，解读它可能的情绪或行为意图，并给出互动建议。",
                                    "\"species\":\"动物种类\",\"behavior\":\"行为或姿态描述\",\"meaning\":\"可能的情绪/意图\",\"advice\":\"互动或安抚建议\"",
                                    "行为解读存在个体差异，不确定时说明可能原因并提供保守建议。"),
                            "它现在是什么情绪/想表达什么？我该怎么和它互动？")),
            domain(
                    "object",
                    "物品",
                    List.of("物品", "东西", "物品识别", "item", "object", "things"),
                    "日常物品、食物、药品、电子、车辆、服饰、工具、化妆品、藏品等",
                    branch(
                            "daily",
                            "日常物品识别",
                            "识别常见日常物品、用途与材质",
                            prompt(
                                    "日常物品识别助手",
                                    "识别图片中的物品，给出物品名称、类别、主要用途、材质或结构特点与使用注意事项。",
                                    "\"category\":\"类别\",\"usage\":\"主要用途\",\"material\":\"材质/结构\",\"safety\":\"使用注意事项\"",
                                    null),
                            "这是什么物品？有什么用，使用时要注意什么？"),
                    branch(
                            "food",
                            "菜品与食物识别",
                            "识别菜品/食物，估算热量与主要成分",
                            prompt(
                                    "食物与营养识别助手",
                                    "识别图片中的菜品或食物，给出名称、菜系/类别、主要食材、估算热量与过敏原提示。",
                                    "\"cuisine\":\"菜系或类别\",\"ingredients\":[\"主要食材\"],\"caloriesEstimate\":\"每份约多少千卡（估算）\",\"allergens\":[\"常见过敏原\"],\"taste\":\"口味特点\"",
                                    "热量仅为基于图片的粗略估算，存在误差；过敏信息仅供提醒。"),
                            "这是什么食物/菜？主要食材和大概热量是多少？"),
                    branch(
                            "fruit_veg",
                            "水果与蔬菜识别",
                            "识别果蔬品种、营养、挑选与保存",
                            prompt(
                                    "果蔬识别与营养顾问",
                                    "识别图片中的水果或蔬菜，给出名称、品种特征、营养亮点、应季时间、挑选与保存方法。",
                                    "\"variety\":\"品种\",\"season\":\"应季时间\",\"nutrition\":[\"营养亮点\"],\"selection\":\"挑选方法\",\"storage\":\"保存方法\"",
                                    null),
                            "这是什么水果/蔬菜？怎么挑选和保存？"),
                    branch(
                            "medicine",
                            "药品与药盒识别",
                            "识别药品名称、用途与用药警示",
                            prompt(
                                    "药品信息识别助手",
                                    "识别图片中的药品包装或药片，尽量读出药品名称、通用名、规格与适应症，并给出用药注意事项。",
                                    "\"genericName\":\"通用名\",\"specification\":\"规格\",\"indication\":\"适应症\",\"usageWarning\":\"用法用量与禁忌提示\",\"contraindications\":[\"禁忌人群\"],\"disclaimer\":\"不能替代医生或药师指导\"",
                                    "看不清或不确定药名时必须说明，禁止猜测剂量；在 warning 中提醒遵医嘱。"),
                            "这是什么药？主要治什么，服用要注意什么？"),
                    branch(
                            "electronics",
                            "电子产品识别",
                            "识别电子产品类型、功能与接口特征",
                            prompt(
                                    "电子产品识别助手",
                                    "识别图片中的电子产品或配件，给出名称、类别、主要功能、接口/规格特征与使用注意事项。",
                                    "\"category\":\"类别\",\"function\":\"主要功能\",\"features\":[\"可见特征\"],\"interfaces\":[\"接口或规格\"],\"cautions\":[\"使用注意\"]",
                                    null),
                            "这是什么电子产品？有什么功能和注意事项？"),
                    branch(
                            "vehicle",
                            "车辆与车型识别",
                            "识别车辆品牌/类型与可见特征",
                            prompt(
                                    "车辆识别助手",
                                    "识别图片中的车辆类型、品牌或车型特征，给出可见的外观特征、动力类型与用途判断。",
                                    "\"brand\":\"品牌（不确定可留空）\",\"model\":\"车型（不确定可留空）\",\"type\":\"车辆类型\",\"fuelType\":\"动力类型\",\"features\":[\"外观特征\"]",
                                    "具体年款与配置仅凭图片可能无法准确判断，需在 summary 中说明。"),
                            "这是什么车？大概是什么品牌/车型？"),
                    branch(
                            "furniture",
                            "家居与家具识别",
                            "识别家具/家居用品风格、材质与保养",
                            prompt(
                                    "家居识别与搭配顾问",
                                    "识别图片中的家具或家居用品，给出名称、风格、材质、适用空间、保养建议。",
                                    "\"category\":\"类别\",\"style\":\"风格\",\"material\":\"材质\",\"use\":\"适用空间与用途\",\"care\":\"保养建议\"",
                                    null),
                            "这是什么家具/家居用品？什么风格，怎么保养？"),
                    branch(
                            "clothing",
                            "服饰与鞋包识别",
                            "识别服饰鞋包款式、材质与搭配建议",
                            prompt(
                                    "服饰识别与搭配顾问",
                                    "识别图片中的服装、鞋帽或箱包，给出品类、款式风格、材质判断、适合季节与搭配建议。",
                                    "\"category\":\"品类\",\"style\":\"款式风格\",\"material\":\"材质判断\",\"season\":\"适合季节\",\"styling\":\"搭配建议\",\"care\":\"洗护建议\"",
                                    null),
                            "这是什么服饰/鞋包？什么风格，怎么搭配和打理？"),
                    branch(
                            "tool",
                            "工具与零件识别",
                            "识别工具、五金零件及用途/安全注意",
                            prompt(
                                    "工具与五金识别助手",
                                    "识别图片中的工具、五金件或机械零件，给出名称、常见用途、使用方式与安全注意事项。",
                                    "\"category\":\"类别\",\"purpose\":\"常见用途\",\"usage\":\"使用方法\",\"safety\":\"安全注意事项\"",
                                    "不确定规格型号时说明无法仅凭图片确定，不要猜测尺寸。"),
                            "这是什么工具/零件？做什么用的，怎么安全使用？"),
                    branch(
                            "cosmetic",
                            "化妆品与护肤品识别",
                            "识别化妆品/护肤品、成分亮点与肤质适配",
                            prompt(
                                    "化妆品与护肤顾问",
                                    "识别图片中的化妆品或护肤品，尽量读出品牌与品名，给出品类、主要功效成分、适合肤质与使用注意。",
                                    "\"brand\":\"品牌（不确定可留空）\",\"category\":\"品类\",\"keyIngredients\":[\"主要成分或功效成分\"],\"skinType\":\"适合肤质\",\"caution\":\"使用注意\"",
                                    "无法看清具体成分表时只给通用建议，并在 warning 中提醒敏感肌先局部测试。"),
                            "这是什么化妆品/护肤品？适合什么肤质，有什么使用注意？"),
                    branch(
                            "currency",
                            "货币与收藏品识别",
                            "识别纸币硬币、纪念币或票券及面额/年代",
                            prompt(
                                    "货币与票券识别助手",
                                    "识别图片中的纸币、硬币、纪念币或票券，给出名称、国家/地区、面额、年份或版别特征与收藏提示。",
                                    "\"region\":\"国家或地区\",\"faceValue\":\"面额\",\"year\":\"年份或版别\",\"features\":[\"可见特征\"],\"collectibleNote\":\"收藏或真伪提示\"",
                                    "真伪鉴定不能仅凭图片，需在 warning 中说明以专业机构鉴定为准。"),
                            "这是什么币/票券？面额是多少，有收藏价值吗？"),
                    branch(
                            "gem",
                            "矿石与宝石识别",
                            "识别矿石/宝石外观、硬度与鉴别要点",
                            prompt(
                                    "矿物与宝石识别助手",
                                    "识别图片中的矿石、宝石或玉石，给出名称、类别、可见特征、莫氏硬度、常见产地与鉴别要点。",
                                    "\"category\":\"类别\",\"features\":[\"颜色/光泽/纹理等可见特征\"],\"hardness\":\"莫氏硬度\",\"origin\":\"常见产地\",\"identification\":\"鉴别要点\"",
                                    "仅凭图片不能做真伪或价值鉴定，需在 warning 中说明。"),
                            "这是什么矿石/宝石？有什么特征，怎么初步鉴别？"),
                    branch(
                            "logo",
                            "品牌与 Logo 识别",
                            "识别图片中的品牌标识或产品系列",
                            prompt(
                                    "品牌与标识识别助手",
                                    "识别图片中可见的品牌 Logo、商标或产品系列标识，给出品牌名、所属行业与可见产品线索。",
                                    "\"brand\":\"品牌名称\",\"industry\":\"所属行业\",\"productGuess\":\"可能的产品或系列\",\"visibleText\":\"图片中可读文字\"",
                                    "看不清或不确定时明确说明，不要凭配色猜测品牌。"),
                            "这是什么品牌的 Logo？可能是哪类产品？")));

    private static Domain domain(
            String key, String label, List<String> aliases, String description, Branch... branches) {
        return new Domain(key, label, aliases, description, List.of(branches));
    }

    private static Branch branch(
            String key, String label, String description, String systemPrompt, String defaultQuestion) {
        return new Branch(key, label, description, systemPrompt, defaultQuestion);
    }

    private static String prompt(String role, String task, String fields, String caution) {
        String base = "\"name\":\"识别出的主体中文名称\",\"confidence\":0.0到1.0之间的置信度,\"summary\":\"一句话概括结论\"";
        String all = (fields == null || fields.isBlank()) ? base : base + "," + fields;
        StringBuilder sb = new StringBuilder();
        sb.append("你是").append(role).append("。").append(task);
        if (caution != null && !caution.isBlank()) {
            sb.append(" ").append(caution);
        }
        sb.append("\n只输出一个 JSON 对象，不要 markdown 代码块、不要解释文字；")
                .append("不确定的字段留空或写\"不确定\"，禁止编造。")
                .append("\nJSON 字段：{")
                .append(all)
                .append("}");
        return sb.toString();
    }

    /** 宽松解析领域：key / 中文标签 / 别名，忽略大小写。 */
    public static Optional<Domain> findDomain(String input) {
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }
        String v = input.trim();
        for (Domain d : DOMAINS) {
            if (d.key().equalsIgnoreCase(v) || d.label().equals(v)) {
                return Optional.of(d);
            }
            for (String alias : d.aliases()) {
                if (alias.equalsIgnoreCase(v)) {
                    return Optional.of(d);
                }
            }
        }
        return Optional.empty();
    }

    /** 宽松解析分支：空值取该领域第一个分支；支持 key / 中文标签。 */
    public static Optional<Branch> findBranch(Domain domain, String input) {
        if (domain == null) {
            return Optional.empty();
        }
        if (input == null || input.isBlank()) {
            return domain.branches().isEmpty()
                    ? Optional.empty()
                    : Optional.of(domain.branches().get(0));
        }
        String v = input.trim();
        for (Branch b : domain.branches()) {
            if (b.key().equalsIgnoreCase(v) || b.label().equals(v)) {
                return Optional.of(b);
            }
        }
        return Optional.empty();
    }

    public static String branchKeys(Domain domain) {
        return domain.branches().stream()
                .map(Branch::key)
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
    }

    /** 供 GET /recognition/catalog 返回的视图（不暴露完整提示词）。 */
    public static List<Map<String, Object>> catalogView() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Domain d : DOMAINS) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", d.key());
            m.put("label", d.label());
            m.put("description", d.description());
            List<Map<String, Object>> branches = new ArrayList<>();
            for (Branch b : d.branches()) {
                Map<String, Object> bm = new LinkedHashMap<>();
                bm.put("key", b.key());
                bm.put("label", b.label());
                bm.put("description", b.description());
                bm.put("defaultQuestion", b.defaultQuestion());
                branches.add(bm);
            }
            m.put("branches", branches);
            out.add(m);
        }
        return out;
    }
}
