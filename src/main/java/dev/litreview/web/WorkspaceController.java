package dev.litreview.web;

import dev.litreview.model.*;
import dev.litreview.service.WorkspaceService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@Controller
public class WorkspaceController {
    private final WorkspaceService workspace;
    public WorkspaceController(WorkspaceService workspace){this.workspace=workspace;}
    @GetMapping({"/workspace","/search","/library","/agent","/reports","/reviews","/routines","/admin"})
    public String page(@RequestParam(name="q",required=false) String q,Model model,jakarta.servlet.http.HttpServletRequest request){
        String path=request.getRequestURI();String view=path.equals("/")?"workspace":path.substring(1);
        if(path.equals("/agent"))return "redirect:/app/agent";
        model.addAttribute("view",view);model.addAttribute("state",workspace.state());model.addAttribute("query",q==null?"":q);
        model.addAttribute("results",path.equals("/search")&&q!=null?workspace.search(q):List.of());
        model.addAttribute("searchMessages",workspace.searchMessages());return "workspace";
    }
    @PostMapping("/library/add") public String add(@RequestParam String doi){workspace.add(doi);return "redirect:/library";}
    @PostMapping("/library/remove") public String remove(@RequestParam String doi){workspace.remove(doi);return "redirect:/library";}
    @PostMapping("/reports/create") public String report(@RequestParam String question){workspace.report(question);return "redirect:/reports";}
    @GetMapping("/reports/{id}/download")@ResponseBody public org.springframework.http.ResponseEntity<String> reportDownload(@PathVariable String id){var report=workspace.state().reports.stream().filter(r->r.id.equals(id)).findFirst().orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));return org.springframework.http.ResponseEntity.ok().header("Content-Disposition","attachment; filename=\"research-report.md\"").contentType(org.springframework.http.MediaType.parseMediaType("text/markdown;charset=UTF-8")).body(report.content);}
    @PostMapping("/reviews/create") public String review(@RequestParam String title,@RequestParam String question,@RequestParam(defaultValue="") String criteria){workspace.review(title,question,criteria);return "redirect:/reviews";}
    @PostMapping("/reviews/screen") public String screen(@RequestParam String id,@RequestParam String doi,@RequestParam String decision,@RequestParam(defaultValue="") String reason){workspace.screen(id,doi,decision,reason);return "redirect:/reviews";}
    @PostMapping("/routines/create") public String routine(@RequestParam String name,@RequestParam String query,@RequestParam(defaultValue="weekly") String frequency){workspace.routine(name,query,frequency);return "redirect:/routines";}
    @PostMapping("/routines/toggle") public String toggle(@RequestParam String id){workspace.toggleRoutine(id);return "redirect:/routines";}
    @PostMapping("/routines/run") public String run(@RequestParam String id){workspace.runRoutine(id);return "redirect:/routines";}
    @PostMapping("/agent/ask") public String ask(@RequestParam String question,@RequestParam(defaultValue="feynman") String engine){var session=workspace.ask(question,engine);return "redirect:/app/agent?session="+session.id;}
    @PostMapping("/agent/remove") public String removeAgentSession(@RequestParam String id){workspace.removeSession(id);return "redirect:/agent";}
    @PostMapping("/admin/members/add") public String member(@RequestParam String name){workspace.addMember(name);return "redirect:/admin";}
    @PostMapping("/admin/members/remove") public String removeMember(@RequestParam String name){workspace.removeMember(name);return "redirect:/admin";}
}
