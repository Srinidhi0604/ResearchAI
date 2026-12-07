package dev.litreview.service;
import com.fasterxml.jackson.databind.*;
import dev.litreview.model.Paper;
import org.springframework.stereotype.Service;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class LiteratureSearchService {
    private final org.springframework.web.client.RestClient client=HttpClients.bounded();private final ObjectMapper json=new ObjectMapper();
    public record Result(List<Paper> papers,List<String> messages){}
    public Result search(String query,List<Paper> library){
        if(query==null||query.isBlank())return new Result(List.of(),List.of());
        List<String> messages=new ArrayList<>();LinkedHashMap<String,Paper> papers=new LinkedHashMap<>();
        library.stream().filter(p->score(p,query)>0).sorted(Comparator.comparingDouble((Paper p)->score(p,query)).reversed()).limit(30).forEach(p->papers.put(p.getDoi().isBlank()?p.getId():p.getDoi().toLowerCase(Locale.ROOT),p));
        messages.add(papers.size()+" matching papers in your library (text relevance)");
        String q=URLEncoder.encode(query,StandardCharsets.UTF_8);
        try{
            String key=System.getenv("OPENALEX_API_KEY");String url="https://api.openalex.org/works?search="+q+"&per_page=30"+(key==null?"":"&api_key="+URLEncoder.encode(key,StandardCharsets.UTF_8));
            JsonNode works=json.readTree(client.get().uri(URI.create(url)).retrieve().body(String.class)).path("results");
            for(JsonNode work:works){String doi=work.path("doi").asText("").replaceFirst("(?i)^https?://doi.org/","");if(doi.isBlank())continue;List<String> authors=new ArrayList<>();work.path("authorships").forEach(a->authors.add(a.path("author").path("display_name").asText()));Paper p=new Paper(work.path("title").asText(),String.join(" and ",authors),work.path("publication_year").asText(),doi);p.setMetadataVerified(true);p.setSourceUrl(work.path("primary_location").path("landing_page_url").asText(""));TreeMap<Integer,String> words=new TreeMap<>();work.path("abstract_inverted_index").fields().forEachRemaining(e->e.getValue().forEach(pos->words.put(pos.asInt(),e.getKey())));p.setAbstractText(String.join(" ",words.values()));p.setRetrievalStatus("OpenAlex search result");papers.putIfAbsent(doi.toLowerCase(Locale.ROOT),p);}messages.add("OpenAlex: "+works.size()+" results; provider relevance ranking");
        }catch(Exception e){messages.add("OpenAlex unavailable or rate limited; trying Crossref.");}
        if(papers.size()<5)try{
            JsonNode works=json.readTree(client.get().uri(URI.create("https://api.crossref.org/works?query.bibliographic="+q+"&rows=20")).retrieve().body(String.class)).path("message").path("items");
            for(JsonNode w:works){String doi=w.path("DOI").asText("");if(doi.isBlank())continue;List<String>a=new ArrayList<>();w.path("author").forEach(n->a.add((n.path("given").asText("")+" "+n.path("family").asText("")).trim()));Paper p=new Paper(w.path("title").path(0).asText("Untitled"),String.join(" and ",a),w.path("published").path("date-parts").path(0).path(0).asText(""),doi);p.setMetadataVerified(true);p.setAbstractText(org.jsoup.Jsoup.parse(w.path("abstract").asText("")).text());p.setRetrievalStatus("Crossref search result");papers.putIfAbsent(doi.toLowerCase(Locale.ROOT),p);}messages.add("Crossref: "+works.size()+" results");
        }catch(Exception e){messages.add("Crossref unavailable. Your local library is still searchable.");}
        return new Result(new ArrayList<>(papers.values()),messages);
    }
    private double score(Paper p,String query){String title=p.getTitle().toLowerCase(Locale.ROOT),text=(p.getAbstractText()+" "+p.getFullText()).toLowerCase(Locale.ROOT);double score=0;for(String term:query.toLowerCase(Locale.ROOT).split("\\W+")){if(term.length()<3||Set.of("the","and","for","are","what","with","does","how","from","that").contains(term))continue;if(title.contains(term))score+=5;if(text.contains(term))score++;}return score;}
}
