package dev.litreview.service;

import com.fasterxml.jackson.databind.*;
import dev.litreview.model.Paper;
import org.springframework.stereotype.Service;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Public-corpus discovery followed by explainable local ranking. */
@Service
public class LiteratureSearchService {
    private final org.springframework.web.client.RestClient client=HttpClients.bounded();
    private final ObjectMapper json=new ObjectMapper();
    private static final int MAX_CANDIDATES=1000;
    private static final Set<String> STOP=Set.of("the","and","for","are","what","with","does","how","from","that","this","into","using","about","their","have","been","can","will","could","should","paper","study","research","identify","compare","novel","target","targets","include","including","perform","assess","assessment","build","make","list","every","much","many","say","find","findings","evidence","question","based","among","across","effect","effects","impact","impacts","use","used","role","roles","associated","related","review","systematic","analysis","analyze","evaluate","evaluation","investigate","investigated");
    public record Result(List<Paper> papers,List<String> messages){}

    public Result search(String query,List<Paper> library){
        if(query==null||query.isBlank())return new Result(List.of(),List.of());
        List<String> messages=new ArrayList<>();LinkedHashMap<String,Paper> papers=new LinkedHashMap<>();
        library.stream().filter(p->score(p,query)>0).sorted(Comparator.comparingDouble((Paper p)->score(p,query)).reversed()).forEach(p->papers.put(key(p),p));
        int localCount=papers.size();messages.add(localCount+" matching papers in your library");

        // Semantic retrieval finds conceptually related work even when it uses different terminology.
        int semanticCount=0;
        try{
            String semantic=URLEncoder.encode(query.substring(0,Math.min(2000,query.length())),StandardCharsets.UTF_8);
            JsonNode works=json.readTree(client.get().uri(URI.create("https://api.openalex.org/works?search.semantic="+semantic+"&per_page=50")).retrieve().body(String.class)).path("results");
            for(JsonNode work:works)if(addWork(work,papers,"OpenAlex semantic candidate"))semanticCount++;
            messages.add("OpenAlex semantic search: "+semanticCount+" candidate papers");
        }catch(Exception e){messages.add("OpenAlex semantic search unavailable; continuing with broad text search.");}

        int retrieved=0,pages=0;
        try{
            String key=System.getenv("OPENALEX_API_KEY");String q=URLEncoder.encode(query,StandardCharsets.UTF_8);
            // OpenAlex permits at most 100 works per page. Scan 10 pages, not an invalid 200-row request.
            for(int page=1;page<=MAX_CANDIDATES/100;page++){
                String url="https://api.openalex.org/works?search="+q+"&per_page=100&page="+page+(key==null||key.isBlank()?"":"&api_key="+URLEncoder.encode(key,StandardCharsets.UTF_8));
                JsonNode works=json.readTree(client.get().uri(URI.create(url)).retrieve().body(String.class)).path("results");pages++;
                if(!works.isArray()||works.isEmpty())break;
                for(JsonNode work:works){retrieved++;addWork(work,papers,"OpenAlex text candidate");}
                if(works.size()<100)break;
            }
            messages.add("OpenAlex text search: scanned "+retrieved+" candidates across "+pages+" pages");
        }catch(Exception e){messages.add("OpenAlex text search unavailable or rate limited.");}

        if(papers.size()-localCount<5)try{
            JsonNode works=json.readTree(client.get().uri(URI.create("https://api.crossref.org/works?query.bibliographic="+URLEncoder.encode(query,StandardCharsets.UTF_8)+"&rows=20")).retrieve().body(String.class)).path("message").path("items");
            int count=0;for(JsonNode w:works){String doi=w.path("DOI").asText("");if(doi.isBlank())continue;List<String>a=new ArrayList<>();w.path("author").forEach(n->a.add((n.path("given").asText("")+" "+n.path("family").asText("")).trim()));Paper p=new Paper(w.path("title").path(0).asText("Untitled"),String.join(" and ",a),w.path("published").path("date-parts").path(0).path(0).asText(""),doi);p.setMetadataVerified(true);p.setAbstractText(org.jsoup.Jsoup.parse(w.path("abstract").asText("")).text());p.setRetrievalStatus("Crossref text candidate");p.setVenue(w.path("container-title").path(0).asText(""));p.setCitedBy(w.path("is-referenced-by-count").asInt(0));papers.putIfAbsent(key(p),p);count++;}messages.add("Crossref fallback: "+count+" additional records");
        }catch(Exception e){messages.add("Crossref unavailable; local and OpenAlex candidates remain searchable.");}

        List<Paper> ranked=papers.values().stream().sorted(Comparator.comparingDouble((Paper p)->score(p,query)+ (p.getRetrievalStatus().startsWith("OpenAlex semantic")?6:0)).reversed()).toList();
        messages.add("Screened "+ranked.size()+" distinct candidates; results ordered by title/abstract/full-text relevance");
        return new Result(ranked,messages);
    }

    private boolean addWork(JsonNode work,Map<String,Paper> papers,String status){
        String doi=work.path("doi").asText("").replaceFirst("(?i)^https?://doi.org/","");if(doi.isBlank())return false;
        List<String> authors=new ArrayList<>();work.path("authorships").forEach(a->authors.add(a.path("author").path("display_name").asText()));
        Paper p=new Paper(work.path("title").asText(),String.join(" and ",authors),work.path("publication_year").asText(),doi);p.setMetadataVerified(true);p.setSourceUrl(work.path("primary_location").path("landing_page_url").asText(""));
        TreeMap<Integer,String> words=new TreeMap<>();work.path("abstract_inverted_index").fields().forEachRemaining(e->e.getValue().forEach(pos->words.put(pos.asInt(),e.getKey())));p.setAbstractText(String.join(" ",words.values()));p.setRetrievalStatus(status);
        p.setVenue(work.path("primary_location").path("source").path("display_name").asText(""));p.setCitedBy(work.path("cited_by_count").asInt(0));p.setOpenAccessUrl(work.path("open_access").path("oa_url").asText(""));
        String k=key(p);Paper existing=papers.get(k);if(existing==null){papers.put(k,p);return true;}
        if(existing.getVenue().isBlank())existing.setVenue(p.getVenue());
        if(existing.getCitedBy()==0)existing.setCitedBy(p.getCitedBy());
        if(existing.getOpenAccessUrl().isBlank())existing.setOpenAccessUrl(p.getOpenAccessUrl());
        if(existing.getAbstractText().isBlank()&&!p.getAbstractText().isBlank())existing.setAbstractText(p.getAbstractText());
        if(existing.getTitle().isBlank()||existing.getTitle().equals("Untitled paper"))existing.setTitle(p.getTitle());
        if(existing.getRetrievalStatus().contains("semantic"))existing.setRetrievalStatus("OpenAlex semantic and text candidate");
        return false;
    }
    private String key(Paper p){return p.getDoi().isBlank()?p.getId():p.getDoi().toLowerCase(Locale.ROOT);}
    private double score(Paper p,String query){
        String title=Objects.toString(p.getTitle(),"").toLowerCase(Locale.ROOT),abstractText=Objects.toString(p.getAbstractText(),"").toLowerCase(Locale.ROOT),full=Objects.toString(p.getFullText(),"").toLowerCase(Locale.ROOT),conclusion=Objects.toString(p.getConclusionText(),"").toLowerCase(Locale.ROOT);
        Set<String> terms=new LinkedHashSet<>();for(String t:query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(t.length()>2&&!STOP.contains(t))terms.add(t);if(terms.isEmpty())return 0;
        double score=0;int matched=0;for(String term:terms){boolean inTitle=title.contains(term),inAbstract=abstractText.contains(term),inBody=full.contains(term)||conclusion.contains(term);if(inTitle||inAbstract||inBody)matched++;if(inTitle)score+=5;if(inAbstract)score+=2;if(inBody)score+=1;}
        double coverage=(double)matched/terms.size();return score*(0.55+0.45*coverage);
    }
}
