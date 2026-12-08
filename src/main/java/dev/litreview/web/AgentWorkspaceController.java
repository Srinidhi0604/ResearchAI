package dev.litreview.web;

import dev.litreview.model.Paper;
import dev.litreview.model.WorkspaceState;
import dev.litreview.research.ResearchMarkdown;
import dev.litreview.research.ResearchRun;
import dev.litreview.service.BibService;
import dev.litreview.service.DoiService;
import dev.litreview.service.PdfExtractionService;
import dev.litreview.service.WorkspaceService;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

@Controller
public class AgentWorkspaceController {
    private final WorkspaceService workspace;
    private final PdfExtractionService pdf;
    private final BibService bib;
    private final DoiService dois;
    private final ResearchRun research;
    public AgentWorkspaceController(WorkspaceService workspace,PdfExtractionService pdf,BibService bib,DoiService dois,ResearchRun research){this.workspace=workspace;this.pdf=pdf;this.bib=bib;this.dois=dois;this.research=research;}

    @GetMapping("/app/agent") public String page(){return "agent-workspace";}
    @GetMapping("/app/agent/{id}/report") public String print(@PathVariable String id,org.springframework.ui.Model model){var s=find(id);if(s.report==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"This run has no report to print");model.addAttribute("run",s);return "agent-report";}

    @GetMapping("/api/agent/sessions") @ResponseBody
    public List<Map<String,Object>> sessions(){return workspace.state().sessions.stream().map(s->{Map<String,Object> item=new LinkedHashMap<>();item.put("id",s.id);item.put("question",s.question);item.put("phase",s.phase);item.put("created",s.created);item.put("sourceCount",s.sources.size());return item;}).toList();}

    @GetMapping("/api/agent/sessions/{id}") @ResponseBody
    public WorkspaceState.AgentSession session(@PathVariable String id){return find(id);}

    @PostMapping(value="/api/agent/ask",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseBody
    public Map<String,String> ask(@RequestParam String question,@RequestParam(defaultValue="balanced") String mode,@RequestParam(name="files",required=false) List<MultipartFile> files){
        if(question==null||question.isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a research question");
        List<Paper> imported=new ArrayList<>();
        try {
            List<MultipartFile> pdfFiles=new ArrayList<>();
            if(files!=null)for(MultipartFile file:files)if(!file.isEmpty()){
                String name=Optional.ofNullable(file.getOriginalFilename()).orElse("upload").toLowerCase(Locale.ROOT);
                if(name.endsWith(".bib"))imported.addAll(bib.parse(new String(file.getBytes(),StandardCharsets.UTF_8)));
                else if(name.endsWith(".pdf"))pdfFiles.add(file);
                else throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Attach PDF or BibTeX files only");
            }
            for(int i=0;i<pdfFiles.size();i++){
                Paper paper=i<imported.size()?imported.get(i):new Paper("PDF paper "+(i+1),"Unknown authors","—","");
                pdf.process(paper,pdfFiles.get(i));
                if(!paper.getDoi().isBlank()&&!paper.isMetadataVerified()){
                    List<Paper> matches=dois.fetch(paper.getDoi());
                    if(!matches.isEmpty()&&matches.get(0).isMetadataVerified()){
                        Paper citation=matches.get(0);paper.setTitle(citation.getTitle());paper.setAuthors(citation.getAuthors());paper.setYear(citation.getYear());paper.setOriginalBibtex(citation.getOriginalBibtex());paper.setMetadataVerified(true);
                    }
                }
                if(i>=imported.size())imported.add(paper);
            }
            if(!imported.isEmpty())workspace.importPapers(imported);
        }catch(ResponseStatusException e){throw e;}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Could not import attachment: "+e.getMessage(),e);}
        WorkspaceState.AgentSession session=research.start(question,mode);
        return Map.of("id",session.id,"attached",String.valueOf(imported.size()));
    }

    @PostMapping("/api/agent/sessions/{id}/remove") @ResponseBody
    public Map<String,Boolean> remove(@PathVariable String id){find(id);workspace.removeSession(id);return Map.of("removed",true);}

    @GetMapping("/api/agent/sessions/{id}/report.md") @ResponseBody
    public ResponseEntity<String> report(@PathVariable String id){var s=find(id);return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"research-agent-report.md\"").contentType(MediaType.parseMediaType("text/markdown;charset=UTF-8")).body(ResearchMarkdown.report(s));}

    /** Starts gap finding for a finished Balanced or Deep session. */
    @PostMapping("/api/agent/sessions/{id}/gaps") @ResponseBody
    public Map<String,String> findGaps(@PathVariable String id){
        find(id);
        try{research.startGaps(id);}catch(IllegalStateException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage());}catch(NoSuchElementException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,e.getMessage());}
        return Map.of("gapStatus","queued");
    }

    @GetMapping("/api/agent/sessions/{id}/gaps.md") @ResponseBody
    public ResponseEntity<String> gaps(@PathVariable String id){var s=find(id);if(s.gaps.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"No research gaps for this session yet");return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"research-gaps.md\"").contentType(MediaType.parseMediaType("text/markdown;charset=UTF-8")).body(ResearchMarkdown.gaps(s));}

    @GetMapping("/api/agent/sessions/{id}/table.csv") @ResponseBody
    public ResponseEntity<String> table(@PathVariable String id){var s=find(id);StringBuilder csv=new StringBuilder("Title,Authors,Year,DOI,Abstract,Conclusion,Abstract Focus,Key Contributions,Drawbacks / Gaps,Future Work\n");for(Paper p:s.sources){List<String> row=new ArrayList<>(List.of(p.getTitle(),p.getAuthors(),p.getYear(),p.getDoi(),p.getAbstractText(),p.getConclusionText()));for(String field:List.of("Abstract Focus","Key Contributions (with metrics)","Drawbacks / Gaps","Future Work"))row.add(p.getInsights().stream().filter(i->i.getField().equals(field)).map(i->i.getValue()).findFirst().orElse(""));csv.append(row.stream().map(AgentWorkspaceController::csv).collect(Collectors.joining(","))).append('\n');}return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"research-agent-table.csv\"").contentType(new MediaType("text","csv",StandardCharsets.UTF_8)).body(csv.toString());}

    @GetMapping("/api/agent/sessions/{id}/references.bib") @ResponseBody
    public ResponseEntity<String> references(@PathVariable String id){var s=find(id);return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"references.bib\"").contentType(MediaType.parseMediaType("application/x-bibtex;charset=UTF-8")).body(bib.create(s.sources));}

    private WorkspaceState.AgentSession find(String id){return workspace.state().sessions.stream().filter(s->s.id.equals(id)).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Session not found"));}
    private static String csv(String value){return "\""+(value==null?"":value.replace("\"","\"\"").replaceAll("[\\r\\n]+"," "))+"\"";}
}
