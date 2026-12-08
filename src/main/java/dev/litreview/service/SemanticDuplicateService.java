package dev.litreview.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.litreview.model.Paper;
import dev.litreview.model.WorkspaceState;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

@Service
public class SemanticDuplicateService {
    private final WorkspaceService workspace;
    private final ObjectMapper json=new ObjectMapper();
    private final RestClient client;
    public SemanticDuplicateService(WorkspaceService workspace){this.workspace=workspace;var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());factory.setReadTimeout(Duration.ofSeconds(90));client=RestClient.builder().requestFactory(factory).build();}
    private record Candidate(Paper first,Paper second,double score){}

    public Map<String,Object> scan() {
        String key=System.getenv("OPENROUTER_API_KEY");
        if(key==null||key.isBlank())return Map.of("scanned",0,"message","Configure OpenRouter to run the AI duplicate scan. Title and DOI matches remain available.");
        WorkspaceState state=workspace.state();List<Candidate> candidates=new ArrayList<>();
        for(int i=0;i<state.library.size();i++)for(int j=i+1;j<state.library.size();j++){
            Paper a=state.library.get(i),b=state.library.get(j);
            if(state.duplicateDecisions.stream().anyMatch(d->d.firstId.equals(a.getId())&&d.secondId.equals(b.getId())||d.firstId.equals(b.getId())&&d.secondId.equals(a.getId())))continue;
            int yearA=year(a),yearB=year(b);if(yearA>0&&yearB>0&&Math.abs(yearA-yearB)>2)continue;
            double title=similarity(a.getTitle(),b.getTitle());double abstracts=similarity(a.getAbstractText(),b.getAbstractText());double score=Math.max(title,abstracts);
            if(score>=0.27)candidates.add(new Candidate(a,b,score));
        }
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
        List<Candidate> batch=candidates.stream().limit(10).toList();if(batch.isEmpty())return Map.of("scanned",0,"message","No new candidate pairs need AI review.");
        try {
            List<Map<String,String>> items=new ArrayList<>();for(Candidate c:batch)items.add(Map.of("a",c.first.getId(),"b",c.second.getId(),"titleA",c.first.getTitle(),"titleB",c.second.getTitle(),"yearA",c.first.getYear(),"yearB",c.second.getYear(),"doiA",c.first.getDoi(),"doiB",c.second.getDoi(),"abstractA",clip(c.first.getAbstractText()),"abstractB",clip(c.second.getAbstractText())));
            String prompt="Determine whether each pair is the same underlying scholarly work or version of it. A topical similarity alone is not a duplicate. Different DOIs may identify preprint/published versions. Return only JSON: {\"pairs\":[{\"a\":\"id\",\"b\":\"id\",\"duplicate\":true|false,\"reason\":\"short evidence-based reason\"}]}. Include every input pair. Be conservative when metadata is insufficient. Pairs: "+json.writeValueAsString(items);
            String configured=Optional.ofNullable(System.getenv("OPENROUTER_MODEL")).filter(x->!x.isBlank()).orElse("openrouter/free");
            JsonNode pairs=null;String failure="No valid JSON returned";
            for(String model:new LinkedHashSet<>(List.of(configured,"openrouter/free"))){
                try{
                    Map<String,Object> request=new HashMap<>();request.put("model",model);request.put("temperature",0);request.put("max_tokens",2200);request.put("reasoning",Map.of("enabled",false));request.put("messages",List.of(Map.of("role","system","content","You are a cautious scholarly record deduplication assistant. Output valid JSON only."),Map.of("role","user","content","/no_think "+prompt)));
                    String body=client.post().uri("https://openrouter.ai/api/v1/chat/completions").header("Authorization","Bearer "+key).header("X-Title","EvidenceLab Library").contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(String.class);
                    String answer=json.readTree(body).path("choices").path(0).path("message").path("content").asText("").trim();int open=answer.indexOf('{'),close=answer.lastIndexOf('}');if(open<0||close<open)throw new IllegalStateException("Model returned no visible JSON");pairs=json.readTree(answer.substring(open,close+1)).path("pairs");if(!pairs.isArray())throw new IllegalStateException("Model returned no duplicate decisions");break;
                }catch(Exception modelError){failure=modelError.getMessage()==null?modelError.getClass().getSimpleName():modelError.getMessage();pairs=null;}
            }
            if(pairs==null)throw new IllegalStateException(failure);
            int saved=0,duplicates=0;for(JsonNode row:pairs){String a=row.path("a").asText(),b=row.path("b").asText();if(batch.stream().noneMatch(c->c.first.getId().equals(a)&&c.second.getId().equals(b)))continue;String reason=row.path("reason").asText("").trim();if(reason.isBlank())continue;boolean duplicate=row.path("duplicate").asBoolean(false);workspace.recordDuplicateDecision(a,b,duplicate,reason.substring(0,Math.min(300,reason.length())),"OpenRouter AI");saved++;if(duplicate)duplicates++;}
            return Map.of("scanned",saved,"duplicates",duplicates,"message",saved+" pairs reviewed by AI; "+duplicates+" possible duplicates found.");
        }catch(Exception ex){return Map.of("scanned",0,"message","AI duplicate scan unavailable ("+ex.getClass().getSimpleName()+": "+safeMessage(ex)+"). Existing suggestions remain available.");}
    }
    private String safeMessage(Exception ex){String message=Objects.toString(ex.getMessage(),"");return message.length()>120?message.substring(0,120):message;}
    private int year(Paper p){try{return Integer.parseInt(p.getYear());}catch(Exception ex){return 0;}}
    private String clip(String s){return s==null?"":s.substring(0,Math.min(450,s.length()));}
    private double similarity(String a,String b){Set<String> x=tokens(a),y=tokens(b);if(x.isEmpty()||y.isEmpty())return 0;int common=0;for(String word:x)if(y.contains(word))common++;return (double)common/Math.max(x.size(),y.size());}
    private Set<String> tokens(String value){Set<String> out=new HashSet<>();if(value!=null)for(String word:value.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(word.length()>3&&!Set.of("with","from","that","this","using","study","analysis","research","effects","paper").contains(word))out.add(word);return out;}
}
