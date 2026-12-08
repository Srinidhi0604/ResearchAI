package dev.litreview.service;

import com.fasterxml.jackson.databind.*;
import dev.litreview.model.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.nio.file.*;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.Duration;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;

@Service
public class WorkspaceService {
    private final Path file=Path.of("data","workspace.json");
    private final ObjectMapper mapper=new ObjectMapper();
    private final RestClient client=HttpClients.bounded();
    private WorkspaceState state;
    private final DoiService dois;
    private final DoiContentService content;
    public WorkspaceService(DoiService dois,DoiContentService content){this.dois=dois;this.content=content;try{state=Files.exists(file)?mapper.readValue(file.toFile(),WorkspaceState.class):new WorkspaceState();}catch(Exception e){throw new IllegalStateException("Cannot read saved workspace. Preserve data/workspace.json and repair it before restarting.",e);}}
    public synchronized WorkspaceState state(){return mapper.convertValue(state,WorkspaceState.class);}
    private synchronized void save(){try{Files.createDirectories(file.getParent());Path temp=file.resolveSibling("workspace.json.tmp");mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(),state);try{Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException unsupported){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}}catch(Exception e){throw new IllegalStateException("Cannot save workspace",e);}}
    private final LiteratureSearchService searches=new LiteratureSearchService();
    private List<String> searchMessages=List.of();
    public synchronized List<String> searchMessages(){return searchMessages;}
    public List<Paper> search(String query){return searchDetailed(query).papers();}
    public LiteratureSearchService.Result searchDetailed(String query){var result=searches.search(query,state().library);synchronized(this){searchMessages=result.messages();state.searches++;save();}return result;}
    public synchronized boolean add(String doi) {
        if(doi==null||doi.isBlank())return false;
        doi=doi.replaceFirst("(?i)^https?://doi.org/","");
        for(Paper p:state.library)if(p.getDoi().equalsIgnoreCase(doi))return false;
        List<Paper> found=dois.fetch(doi);if(found.isEmpty())return false;
        Paper p=found.get(0);content.enrich(p);state.library.add(p);save();return true;
    }
    public synchronized void remove(String doi){state.library.removeIf(p->p.getId().equals(doi)||(!doi.isBlank()&&p.getDoi().equalsIgnoreCase(doi)));save();}
    public synchronized void importPapers(List<Paper> papers){for(Paper p:papers){String source=(p.getAbstractText()+" "+p.getFullText()+" "+p.getConclusionText()).replaceAll("\\s+"," ");for(Insight insight:p.getInsights()){if(!insight.getEvidence().isBlank()&&!source.contains(insight.getEvidence().replaceAll("\\s+"," "))){insight.setEvidence("");insight.setValue("Supporting passage failed verification against stored source text.");p.setExtractionMode("Some evidence failed validation; re-extract");}}state.library.removeIf(old->old.getId().equals(p.getId())||(!p.getDoi().isBlank()&&old.getDoi().equalsIgnoreCase(p.getDoi())));state.library.add(p);}state.extractions=state.library.stream().filter(p->!p.getInsights().isEmpty()).count();save();}
    public synchronized WorkspaceState.ResearchReport report(String question) {
        WorkspaceState.ResearchReport r=new WorkspaceState.ResearchReport();r.question=question;
        StringBuilder b=new StringBuilder("# "+question+"\n\n");
        if(state.library.isEmpty())b.append("Add papers to the library before generating a report.\n");
        for(Paper p:state.library){r.dois.add(p.getDoi());b.append("## ").append(p.getTitle()).append(" (").append(p.getYear()).append(")\n");
            b.append("DOI: ").append(p.getDoi()).append("\n\n");
            if(!p.getAbstractText().isBlank())b.append("**Abstract:** ").append(p.getAbstractText()).append("\n\n");
            if(!p.getConclusionText().isBlank())b.append("**Conclusion:** ").append(p.getConclusionText()).append("\n\n");
            p.getInsights().forEach(i->{if(!i.getValue().isBlank())b.append("**").append(i.getField()).append(":** ").append(i.getValue()).append("\n\n");});
        }
        r.content=b.toString();state.reports.add(0,r);save();return r;
    }
    public synchronized WorkspaceState.SystematicReview review(String title,String question,String criteria){WorkspaceState.SystematicReview r=new WorkspaceState.SystematicReview();r.title=title;r.question=question;r.criteria=criteria;state.reviews.add(0,r);save();return r;}
    public synchronized void screen(String id,String doi,String decision,String reason){state.reviews.stream().filter(r->r.id.equals(id)).findFirst().ifPresent(r->{r.decisions.put(doi,decision);r.reasons.put(doi,reason);save();});}
    public synchronized WorkspaceState.ResearchRoutine routine(String name,String query,String frequency){WorkspaceState.ResearchRoutine r=new WorkspaceState.ResearchRoutine();r.name=name;r.query=query;r.frequency=frequency;state.routines.add(0,r);save();return r;}
    public synchronized void toggleRoutine(String id){state.routines.stream().filter(r->r.id.equals(id)).findFirst().ifPresent(r->{r.enabled=!r.enabled;save();});}
    public synchronized void runRoutine(String id){state.routines.stream().filter(r->r.id.equals(id)).findFirst().ifPresent(r->{List<Paper> results=search(r.query);int added=0;for(Paper p:results){if(state.library.stream().noneMatch(old->old.getDoi().equalsIgnoreCase(p.getDoi()))){state.library.add(p);added++;}}r.lastRun=LocalDateTime.now().toString();r.lastResult=results.size()+" papers found; "+added+" new papers saved";save();});}
    /** Adds a new research session at the top of the list. */
    public synchronized void addSession(WorkspaceState.AgentSession session){state.sessions.add(0,session);save();}
    /** Applies a change to a stored session and saves it in one step. Returns false when the session no longer exists. */
    public synchronized boolean updateSession(String id,java.util.function.Consumer<WorkspaceState.AgentSession> change){for(var s:state.sessions)if(s.id.equals(id)){change.accept(s);save();return true;}return false;}
    /** A copy of one session, if it exists. */
    public synchronized Optional<WorkspaceState.AgentSession> session(String id){return state.sessions.stream().filter(s->s.id.equals(id)).findFirst().map(s->mapper.convertValue(s,WorkspaceState.AgentSession.class));}
    /** Stores findings on a library paper only if it still has none, so newer findings and reviewer edits are never overwritten. */
    public synchronized void setInsightsIfMissing(String paperId,List<Insight> insights,String mode){for(Paper p:state.library)if(p.getId().equals(paperId)&&p.getInsights().isEmpty()){p.setInsights(new ArrayList<>(insights));p.setExtractionMode(mode);state.extractions=state.library.stream().filter(x->!x.getInsights().isEmpty()).count();save();return;}}
    public synchronized void removeSession(String id){if(state.sessions.removeIf(session->session.id.equals(id)))save();}
    public synchronized void addMember(String name){if(name!=null&&!name.isBlank()&&!state.teamMembers.contains(name.trim())){state.teamMembers.add(name.trim());save();}}
    public synchronized void removeMember(String name){state.teamMembers.remove(name);save();}
    @Scheduled(fixedDelay=3600000) public synchronized void scheduledRoutines(){for(var r:state.routines){if(!r.enabled)continue;try{LocalDateTime last=r.lastRun.isBlank()?LocalDateTime.MIN:LocalDateTime.parse(r.lastRun);long hours=r.frequency.equals("daily")?24:168;if(Duration.between(last,LocalDateTime.now()).toHours()>=hours)runRoutine(r.id);}catch(Exception ignored){}}}
}
