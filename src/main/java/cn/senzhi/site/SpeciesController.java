package cn.senzhi.site;

import cn.senzhi.Accounts;
import cn.senzhi.KnowledgeApi;
import cn.senzhi.NatureApi;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 图鉴、物种详情、分类树与收藏（张悦文分工对应的 JSP 页面）。 */
@Controller
public class SpeciesController {
  private final NatureApi nature;
  private final KnowledgeApi knowledge;
  private final JdbcTemplate db;

  public SpeciesController(NatureApi nature, KnowledgeApi knowledge, JdbcTemplate db) {
    this.nature = nature;
    this.knowledge = knowledge;
    this.db = db;
  }

  /** 图鉴列表：关键词 + 类别筛选 + 分类节点筛选 + 分页。 */
  @GetMapping("/species")
  public String atlas(@RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String taxon,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    model.addAttribute("section", "species");
    model.addAttribute("q", q);
    model.addAttribute("kind", kind);
    model.addAttribute("taxon", taxon);
    model.addAttribute("offset", offset);
    List<Map<String, Object>> items = nature.species(q, kind, taxon, 21, offset);
    boolean hasNext = items.size() > 20;
    model.addAttribute("items", items.subList(0, Math.min(items.size(), 20)));
    model.addAttribute("hasNext", hasNext);
    return "species";
  }

  /** 物种详情：档案 + 分类路径 + 该物种样本 + 经审核观察记录 + 收藏状态。 */
  @GetMapping("/species/{id}")
  public String detail(HttpServletRequest request, @PathVariable String id, Model model,
      @RequestParam(defaultValue = "") String sampleMedia,
      @RequestParam(defaultValue = "") String sampleSource,
      @RequestParam(defaultValue = "0") int sampleOffset) {
    model.addAttribute("section", "species");
    Map<String, Object> item = nature.speciesOne(id);
    model.addAttribute("sp", item);
    // 完整分类路径：从种级节点沿父链走到根，例如 植物界 > 种子植物门 > ... > 银杏
    model.addAttribute("taxonPath", taxonPathOf(item));
    Accounts.Actor actor = Accounts.current(request);
    String mediaFilter = Accounts.text(sampleMedia, 10);
    String sourceFilter = Accounts.text(sampleSource, 20);
    int offset = Math.max(0, sampleOffset);
    Map<String, Object> samplePage = knowledge.samples(id, mediaFilter, sourceFilter, offset);
    List<Map<String, Object>> samples = (List<Map<String, Object>>) samplePage.get("items");
    for (Map<String, Object> sample : samples) {
      sample.put("has_file", Accounts.truthy(sample.get("has_file")));
    }
    model.addAttribute("samples", samples);
    model.addAttribute("sampleMedia", mediaFilter);
    model.addAttribute("sampleSource", sourceFilter);
    model.addAttribute("sampleOffset", offset);
    model.addAttribute("sampleTotal", samplePage.get("total"));
    model.addAttribute("sampleHasMore", samplePage.get("hasMore"));
    // 图像、音频各自的总数（来自统计接口，供筛选标签显示）
    int imgCount = 0;
    int audCount = 0;
    Object bySpeciesRaw = knowledge.stats().get("bySpecies");
    if (bySpeciesRaw instanceof List) {
      for (Object rowRaw : (List<?>) bySpeciesRaw) {
        if (!(rowRaw instanceof Map)) continue;
        Map<?, ?> row = (Map<?, ?>) rowRaw;
        if (!id.equals(String.valueOf(row.get("species_id")))) continue;
        Object qtyRaw = row.get("qty");
        int qty = qtyRaw instanceof Number ? ((Number) qtyRaw).intValue() : 0;
        if ("IMAGE".equals(row.get("media_type"))) imgCount += qty;
        else if ("AUDIO".equals(row.get("media_type"))) audCount += qty;
      }
    }
    model.addAttribute("imgCount", imgCount);
    model.addAttribute("audCount", audCount);
    // 经审核的观察记录：专家确认过（conclusion_id 指向本物种）的记录，按时间倒序
    model.addAttribute(
        "reviewedObservations",
        db.queryForList(
            "select o.id,o.note,a.display_name as owner_name,"
                + " date_format(o.updated_at,'%Y-%m-%d') as done_date"
                + " from observation o join account a on a.id=o.owner_id"
                + " where o.conclusion_id=? and o.deleted=false order by o.updated_at desc limit 5",
            id));
    if (actor != null) {
      boolean fav = false;
      for (Map<String, Object> f : nature.favorites(request)) {
        if (id.equals(f.get("id"))) {
          fav = true;
          break;
        }
      }
      model.addAttribute("favorited", fav);
    }
    return "species-detail";
  }

  /** 沿 taxon 表父链逐级向上，拼出“界 > 门 > 纲 … > 种”的路径。 */
  private List<Map<String, Object>> taxonPathOf(Map<String, Object> species) {
    List<Map<String, Object>> path = new java.util.ArrayList<>();
    String cur = (String) species.get("taxon_id");
    int guard = 0;
    while (cur != null && guard++ < 12) {
      List<Map<String, Object>> rows =
          db.queryForList("select id,parent_id,name,latin,rank_code from taxon where id=?", cur);
      if (rows.isEmpty()) {
        break;
      }
      path.add(0, rows.get(0)); // 从下往上查，头插保证“根在最前”
      cur = (String) rows.get(0).get("parent_id");
    }
    return path;
  }

  /** 专家提交物种条目修改建议（任务书：经审核后更新公开资料）。 */
  @PostMapping("/species/{id}/suggest")
  public String suggest(HttpServletRequest request, @PathVariable String id,
      @RequestParam String fieldName, @RequestParam String newText, RedirectAttributes redirect) {
    Accounts.Actor actor = Accounts.require(request, "EXPERT");
    if (!Set.of("clue", "habitat", "source").contains(fieldName)) {
      throw Accounts.bad("只能建议修改 识别要点 / 生境 / 资料来源");
    }
    db.update(
        "insert into species_suggestion(species_id,suggester_id,field_name,new_text,state_code)"
            + " values(?,?,?,?,?)",
        id, actor.getId(), fieldName, Accounts.text(newText, 600), "PENDING");
    redirect.addFlashAttribute("flash", "修改建议已提交，等待管理员审核。");
    return "redirect:/species/" + id;
  }

  /** 收藏 / 取消收藏（表单 POST）。 */
  @PostMapping("/species/{id}/favorite")
  public String favorite(HttpServletRequest request, @PathVariable String id,
      RedirectAttributes redirect) {
    Accounts.Actor actor = Accounts.require(request);
    boolean fav = false;
    for (Map<String, Object> f : nature.favorites(request)) {
      if (id.equals(f.get("id"))) {
        fav = true;
        break;
      }
    }
    if (fav) {
      nature.removeFavorite(request, id);
      redirect.addFlashAttribute("flash", "已取消收藏。");
    } else {
      nature.addFavorite(request, id);
      redirect.addFlashAttribute("flash", "已收藏，可在「我的收藏」查看。");
    }
    return "redirect:/species/" + id;
  }

  /** 在物种详情页上传样本（张悦文：物种详情上传样本）。 */
  @PostMapping("/species/{id}/sample")
  public String uploadSample(HttpServletRequest request, @PathVariable String id,
      @RequestParam String media, @RequestParam String source,
      @RequestParam MultipartFile file, RedirectAttributes redirect) {
    knowledge.uploadSample(request, id, media, source, file);
    redirect.addFlashAttribute("flash", "样本已上传，感谢补充。");
    return "redirect:/species/" + id;
  }

  /** 我的收藏。 */
  @GetMapping("/favorites")
  public String favorites(HttpServletRequest request, Model model) {
    Accounts.require(request);
    model.addAttribute("section", "species");
    model.addAttribute("items", nature.favorites(request));
    return "favorites";
  }

  /** 批量取消收藏。 */
  @PostMapping("/favorites/batch-delete")
  public String batchFavorite(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Accounts.Actor actor = Accounts.require(request);
    int removed = 0;
    if (ids != null) {
      for (String id : ids) {
        removed +=
            db.update(
                "delete from favorite where user_id=? and species_id=?",
                actor.getId(), Accounts.text(id, 40));
      }
    }
    redirect.addFlashAttribute("flash", "已取消 " + removed + " 条收藏。");
    return "redirect:/favorites";
  }

  /** 分类目录：递归分类树（先在内存里展平成带缩进的行，交给 JSP 循环渲染）。 */
  @GetMapping("/taxonomy")
  public String taxonomy(Model model) {
    model.addAttribute("section", "species");
    List<Map<String, Object>> flat = new java.util.ArrayList<>();
    for (Map<String, Object> root : nature.taxon()) {
      walkTaxon(root, 0, flat);
    }
    model.addAttribute("rows", flat);
    return "taxonomy";
  }

  @SuppressWarnings("unchecked")
  private void walkTaxon(Map<String, Object> node, int depth, List<Map<String, Object>> flat) {
    Map<String, Object> row = new LinkedHashMap<>(node);
    List<Map<String, Object>> children = (List<Map<String, Object>>) node.get("children");
    row.remove("children");
    row.put("depth", depth);
    row.put("hasChildren", children != null && !children.isEmpty());
    flat.add(row);
    if (children != null) {
      for (Map<String, Object> child : children) {
        walkTaxon(child, depth + 1, flat);
      }
    }
  }

  /** 数据来源说明。 */
  @GetMapping("/credits")
  public String credits(Model model) {
    model.addAttribute("section", "");
    model.addAttribute(
        "credits",
        List.of(
            Map.of("name", "公开样片", "source", "iNaturalist 教学演示照片（CC 许可，见物种档案出处字段）"),
            Map.of("name", "种子特写", "source", "Douglas Goldman, CC BY-SA, iNaturalist 照片 343545534"),
            Map.of("name", "识别模型", "source", "本地部署的 CLIP ViT-B/32 视觉模型（ONNX Runtime 推理）"),
            Map.of("name", "声音辨识", "source", "教学模拟接口，页面已标注“模拟”"),
            Map.of("name", "分类体系", "source", "课程教学整理的常见物种分类演示数据")));
    return "credits";
  }
}
