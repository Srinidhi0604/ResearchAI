package dev.litreview.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClient;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Controller
public class PharmaTrialsController {
    private final RestClient client=RestClient.create();
    private final ObjectMapper mapper=new ObjectMapper();
    public record Trial(String nctId,String title,String status,String phase,String conditions,String interventions,String summary){}
    @GetMapping("/pharma/trials")
    public String trials(@RequestParam(defaultValue="") String q,Model model){
        model.addAttribute("query",q);
        List<Trial> results=new ArrayList<>();
        String error="";
        if(!q.isBlank())try{
            String url="https://clinicaltrials.gov/api/v2/studies?query.term="+URLEncoder.encode(q,StandardCharsets.UTF_8)+"&pageSize=30&format=json";
            JsonNode root=mapper.readTree(client.get().uri(URI.create(url)).retrieve().body(String.class));
            for(JsonNode study:root.path("studies")){
                JsonNode protocol=study.path("protocolSection"),ident=protocol.path("identificationModule"),status=protocol.path("statusModule"),design=protocol.path("designModule"),conditions=protocol.path("conditionsModule"),arms=protocol.path("armsInterventionsModule"),desc=protocol.path("descriptionModule");
                results.add(new Trial(ident.path("nctId").asText(""),ident.path("briefTitle").asText("Untitled trial"),status.path("overallStatus").asText("Unknown"),join(design.path("phases")),join(conditions.path("conditions")),interventions(arms.path("interventions")),desc.path("briefSummary").asText("")));
            }
        }catch(Exception ex){error="ClinicalTrials.gov is unavailable right now. Try again shortly.";}
        model.addAttribute("trials",results);model.addAttribute("error",error);return "pharma-trials";
    }
    private String join(JsonNode values){List<String> names=new ArrayList<>();if(values.isArray())values.forEach(v->names.add(v.asText()));return String.join(", ",names);}
    private String interventions(JsonNode values){List<String> names=new ArrayList<>();if(values.isArray())values.forEach(v->names.add(v.path("name").asText("")));return String.join(", ",names);}
}
