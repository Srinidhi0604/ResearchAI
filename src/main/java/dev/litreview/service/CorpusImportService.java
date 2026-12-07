package dev.litreview.service;

import dev.litreview.model.Paper;
import org.springframework.stereotype.Service;
import org.w3c.dom.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

@Service
public class CorpusImportService {
    private final WorkspaceService workspace;private final DoiService doi;private final DoiContentService content;
    private final ExecutorService workers=Executors.newFixedThreadPool(4);
    private final ExecutorService extractionWorker=Executors.newSingleThreadExecutor();
    private final LlmExtractionService llm=new LlmExtractionService();
    private final PdfExtractionService pdf=new PdfExtractionService(llm);
    public CorpusImportService(WorkspaceService w,DoiService d,DoiContentService c){workspace=w;doi=d;content=c;}
    @jakarta.annotation.PostConstruct public void resume(){workspace.importPapers(workspace.state().library);for(Paper p:workspace.state().library){if(p.getAbstractText().isBlank()&&p.getFullText().isBlank()&&p.getConclusionText().isBlank()){p.setExtractionMode("No readable source text; upload PDF");workspace.importPapers(List.of(p));}if(p.getRetrievalStatus().equals("Queued")||p.getRetrievalStatus().startsWith("Retrieving"))workers.submit(()->retrieve(p));if((p.getExtractionMode().equals("Queued AI extraction")||p.getExtractionMode().equals("Extracting with local AI")||p.getExtractionMode().equals("Some evidence failed validation; re-extract"))&&llm.configured())extract(p.getId());}}
    public record Seed(String title,String year,String doi,String sourceUrl){}
    public List<Seed> spreadsheet(byte[] bytes)throws Exception{
        Map<String,byte[]> entries=new HashMap<>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){ZipEntry e;int total=0;while((e=zip.getNextEntry())!=null){byte[] b=zip.readNBytes(10*1024*1024+1);total+=b.length;if(total>30*1024*1024||b.length>10*1024*1024)throw new IOException("Spreadsheet too large");entries.put(e.getName(),b);}}
        List<String> strings=new ArrayList<>();if(entries.containsKey("xl/sharedStrings.xml")){var nodes=xml(entries.get("xl/sharedStrings.xml")).getElementsByTagName("si");for(int i=0;i<nodes.getLength();i++)strings.add(nodes.item(i).getTextContent());}
        List<Seed> seeds=new ArrayList<>();
        for(var entry:entries.entrySet()){if(!entry.getKey().matches("xl/worksheets/sheet\\d+\\.xml"))continue;var rows=xml(entry.getValue()).getElementsByTagName("row");Map<String,String> headers=new HashMap<>();
            for(int i=0;i<rows.getLength();i++){Map<String,String> values=new HashMap<>();var cells=((Element)rows.item(i)).getElementsByTagName("c");for(int j=0;j<cells.getLength();j++){Element cell=(Element)cells.item(j);String col=cell.getAttribute("r").replaceAll("\\d","");NodeList v=cell.getElementsByTagName("v");String value=v.getLength()>0?v.item(0).getTextContent():cell.getTextContent();if(cell.getAttribute("t").equals("s"))value=strings.get(Integer.parseInt(value));values.put(col,value.trim());}
                if(i==0){values.forEach((k,v)->headers.put(v.toLowerCase(Locale.ROOT),k));continue;}
                String d=values.getOrDefault(headers.getOrDefault("doi","E"),"").replaceFirst("(?i)^https?://(?:dx\\.)?doi.org/","");if(d.isBlank())continue;
                seeds.add(new Seed(values.getOrDefault(headers.getOrDefault("paper title","C"),"Untitled paper"),values.getOrDefault(headers.getOrDefault("publication year","D"),""),d,values.getOrDefault(headers.getOrDefault("full-text / source link","G"),"")));
            }
        }if(seeds.isEmpty())throw new IOException("No DOI rows found. Include DOI and Paper Title columns.");return seeds;
    }
    private Document xml(byte[] bytes)throws Exception{var f=DocumentBuilderFactory.newInstance();f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);f.setFeature("http://xml.org/sax/features/external-general-entities",false);f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);return f.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));}
    public int start(List<Seed> seeds){
        if(seeds.size()>500)throw new IllegalArgumentException("Import at most 500 papers at a time");
        for(Seed seed:seeds){Paper p=new Paper(seed.title(),"Unknown authors",seed.year(),seed.doi());p.setRequestedTitle(seed.title());p.setSourceUrl(seed.sourceUrl());p.setRetrievalStatus("Queued");workspace.importPapers(List.of(p));workers.submit(()->retrieve(p));}return seeds.size();
    }
    private void retrieve(Paper p){
        try{p.setRetrievalStatus("Retrieving metadata and full text");workspace.importPapers(List.of(p));var found=doi.fetch(p.getDoi());
            if(found.isEmpty()||!found.get(0).isMetadataVerified()){Paper exact=doi.exactTitle(p.getRequestedTitle().isBlank()?p.getTitle():p.getRequestedTitle());if(exact!=null){p.setRequestedDoi(p.getDoi());p.setDoi(exact.getDoi());p.setCitationWarning("DOI corrected from "+p.getRequestedDoi()+" using an exact title match in Crossref. Confirm this correction.");found=List.of(exact);}}
            if(!found.isEmpty()&&found.get(0).isMetadataVerified()){Paper verified=found.get(0);p.setTitle(verified.getTitle());p.setAuthors(verified.getAuthors());p.setYear(verified.getYear());p.setMetadataVerified(true);p.setOriginalBibtex(verified.getOriginalBibtex());
                if(titleOverlap(p.getRequestedTitle(),p.getTitle())<0.4)p.setCitationWarning("Supplied title differs substantially from the DOI record. Confirm the intended paper before using this evidence.");}
            content.enrich(p);
            if(!p.isMetadataVerified())p.setRetrievalStatus("DOI metadata could not be verified; "+p.getRetrievalStatus());
        }catch(Exception e){p.setRetrievalStatus("Retrieval failed; upload PDF or retry");}
        finally{workspace.importPapers(List.of(p));}
    }
    private double titleOverlap(String a,String b){Set<String>x=new HashSet<>(Arrays.asList(a.toLowerCase(Locale.ROOT).split("\\W+"))),y=new HashSet<>(Arrays.asList(b.toLowerCase(Locale.ROOT).split("\\W+")));Set<String>stop=Set.of("a","an","and","the","for","of","in","with","to","using");x.removeAll(stop);y.removeAll(stop);int size=Math.min(x.size(),y.size());x.retainAll(y);return size==0?1:(double)x.size()/size;}
    public void publishers(){for(Paper p:workspace.state().library){if(!p.isMetadataVerified()||!p.getConclusionText().isBlank()||p.getSourceUrl().isBlank())continue;workers.submit(()->{try{p.setRetrievalStatus("Retrieving publisher full text");workspace.importPapers(List.of(p));content.publisherFullText(p);}catch(Exception ignored){}finally{p.setRetrievalStatus(p.getConclusionText().isBlank()?(p.getAbstractText().isBlank()?"Metadata only; upload source PDF":"Abstract available; upload PDF for conclusion"):"Full text and conclusion available");workspace.importPapers(List.of(p));}});}}
    public void extract(String id){
          if(!llm.configured())throw new IllegalStateException("Configure an AI provider before extraction. For OpenRouter, set OPENROUTER_API_KEY and restart with tools/start-openrouter.ps1.");
        for(Paper p:workspace.state().library){if(id!=null&&!id.equals(p.getId()))continue;if(p.getAbstractText().isBlank()&&p.getFullText().isBlank())continue;
            p.setExtractionMode("Queued AI extraction");workspace.importPapers(List.of(p));
             extractionWorker.submit(()->{p.setExtractionMode("Extracting with AI");workspace.importPapers(List.of(p));try{
                String raw=p.getFullText();String text=raw.replaceAll("\\s+"," ");
                p.setInsights(llm.extract(p.getDoi(),p.getAbstractText(),pdf.labeled(raw,"results?|findings|evaluation"),text.substring(Math.max(0,text.length()-6000)),passages(text,"limitations? of (?:this|our)|this study has|our (?:study|work|approach|method).{0,80}(?:limited|limitation)|we acknowledge"),passages(text,"future (?:work|research|studies)|further (?:research|work|studies)|we (?:plan|intend) to"),p.getConclusionText()));
                p.setExtractionMode(llm.lastMode());
            }catch(Exception e){p.setExtractionMode("AI extraction failed; original text retained");}workspace.importPapers(List.of(p));});
        }
    }
    public void reparse(){for(Paper p:workspace.state().library){var path=java.nio.file.Path.of("data","pdfs",p.getId()+".pdf");if(java.nio.file.Files.exists(path))workers.submit(()->{try{pdf.process(p,java.nio.file.Files.readAllBytes(path),p.getSourceFile());workspace.importPapers(List.of(p));}catch(Exception e){p.setRetrievalStatus("PDF reparse failed: "+e.getMessage());workspace.importPapers(List.of(p));}});}}
    public void resolveUnverified(){for(Paper p:workspace.state().library)if(!p.isMetadataVerified())workers.submit(()->retrieve(p));}
    private String passages(String text,String terms){int offset=0;for(String sentence:text.split("(?<=[.!?])\\s+")){int start=text.indexOf(sentence,offset);if(start<0)continue;offset=start+sentence.length();if(sentence.toLowerCase(Locale.ROOT).matches(".*(?:"+terms+").*"))return text.substring(start,Math.min(text.length(),start+1200));}return "";}
    public int retry(){List<Seed> seeds=workspace.state().library.stream().filter(p->p.getConclusionText().isBlank()&&!p.getDoi().isBlank()&&!p.getRetrievalStatus().equals("Queued")&&!p.getRetrievalStatus().startsWith("Retrieving")).map(p->new Seed(p.getTitle(),p.getYear(),p.getDoi(),p.getSourceUrl())).toList();return start(seeds);}
}
