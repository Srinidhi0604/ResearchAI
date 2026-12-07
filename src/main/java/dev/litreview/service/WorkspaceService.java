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
    private LiteratureSearchService.Result searchDetailed(String query){var result=searches.search(query,state().library);synchronized(this){searchMessages=result.messages();state.searches++;save();}return result;}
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
    private final FeynmanAgentService feynman=new FeynmanAgentService();
    private final java.util.concurrent.ExecutorService agentWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    public WorkspaceState.AgentSession ask(String question){return ask(question,"evidence");}
    public WorkspaceState.AgentSession ask(String question,String engine){return ask(question,engine,"balanced");}
    public WorkspaceState.AgentSession ask(String question,String engine,String mode){
        if(question==null||question.isBlank())throw new IllegalArgumentException("Enter a research question");
        WorkspaceState.AgentSession a=new WorkspaceState.AgentSession();a.question=question.trim();a.response="Queued — collecting evidence";a.mode=Set.of("fast","balanced","deep").contains(mode)?mode:"balanced";
        synchronized(this){state.sessions.add(0,a);save();}
        agentWorker.submit(()->{try{
            updateAgentPhase(a,"searching");
            LiteratureSearchService.Result searchResult=searchDetailed(question);List<Paper> results=searchResult.papers();
            int maxSources=a.mode.equals("fast")?12:a.mode.equals("deep")?40:24;
            List<Paper> used=engine.equals("feynman")?feynman.sources(question,results,maxSources):results.stream().limit(10).toList();
            synchronized(this){a.candidatesRetrieved=results.size();a.sourcesScreened=results.size();a.sourcesSelected=used.size();a.retrievalSummary=String.join("; ",searchResult.messages())+"; locally screened "+results.size()+" candidates and selected "+used.size()+" for source-grounded synthesis";a.sources=used.stream().map(p->{Paper copy=new Paper(p.getTitle(),p.getAuthors(),p.getYear(),p.getDoi());copy.setId(p.getId());copy.setAbstractText(p.getAbstractText());copy.setFullText(p.getFullText());copy.setConclusionText(p.getConclusionText());copy.setConclusionLabel(p.getConclusionLabel());copy.setRetrievalStatus(p.getRetrievalStatus());copy.setMetadataVerified(p.isMetadataVerified());copy.setSourceFile(p.getSourceFile());copy.setSourceUrl(p.getSourceUrl());copy.setInsights(new ArrayList<>(p.getInsights()));return copy;}).toList();a.phase="reading";save();}
            String response;
            if(engine.equals("feynman")){updateAgentPhase(a,"drafting");response=feynman.research(a.id,question,results,maxSources);}
            else{StringBuilder b=new StringBuilder("Evidence brief — source excerpts, not an AI synthesis\n\n");
                if(results.isEmpty())b.append("No matching evidence found. Check search provider status or upload papers.");
                int i=0;for(Paper p:results.stream().limit(10).toList()){b.append("[").append(++i).append("] ").append(p.getTitle()).append(" (").append(p.getYear()).append(")\nDOI: ").append(p.getDoi()).append("\n");
                    if(!p.getAbstractText().isBlank())b.append("Abstract excerpt: ").append(p.getAbstractText().substring(0,Math.min(1100,p.getAbstractText().length()))).append("\n");
                    if(!p.getConclusionText().isBlank())b.append("Conclusion excerpt: ").append(p.getConclusionText().substring(0,Math.min(1100,p.getConclusionText().length()))).append("\n");
                    for(var insight:p.getInsights())if((insight.getField().contains("Gaps")||insight.getField().equals("Future Work"))&&!insight.getEvidence().isBlank())b.append(insight.getField()).append(": ").append(insight.getEvidence()).append("\n");b.append("\n");}
                b.append("Provider status: ").append(String.join("; ",searchMessages()));response=b.toString();}
            synchronized(this){a.response=response;a.phase="complete";save();}
        }catch(Exception e){synchronized(this){a.response="Research failed: "+e.getMessage();a.phase="failed";save();}}});return a;
    }
    private synchronized void updateAgentPhase(WorkspaceState.AgentSession session,String phase){session.phase=phase;save();}
    public synchronized void removeSession(String id){if(state.sessions.removeIf(session->session.id.equals(id)))save();}
    public synchronized void addMember(String name){if(name!=null&&!name.isBlank()&&!state.teamMembers.contains(name.trim())){state.teamMembers.add(name.trim());save();}}
    public synchronized void removeMember(String name){state.teamMembers.remove(name);save();}
    @Scheduled(fixedDelay=3600000) public synchronized void scheduledRoutines(){for(var r:state.routines){if(!r.enabled)continue;try{LocalDateTime last=r.lastRun.isBlank()?LocalDateTime.MIN:LocalDateTime.parse(r.lastRun);long hours=r.frequency.equals("daily")?24:168;if(Duration.between(last,LocalDateTime.now()).toHours()>=hours)runRoutine(r.id);}catch(Exception ignored){}}}
}
