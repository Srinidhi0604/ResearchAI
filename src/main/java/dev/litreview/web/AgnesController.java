package dev.litreview.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Controller
@RequestMapping("/api/agent/agnes")
public class AgnesController {
    @org.springframework.web.bind.annotation.ExceptionHandler(org.springframework.web.client.RestClientException.class)
    @ResponseBody public org.springframework.http.ResponseEntity<Map<String,String>> upstream(org.springframework.web.client.RestClientException error){
        if(error instanceof org.springframework.web.client.RestClientResponseException response){
            try{JsonNode body=json.readTree(response.getResponseBodyAsString());
                if("video_queue_full".equals(body.path("code").asText()))return org.springframework.http.ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After","30").body(Map.of("code","video_queue_full","message","Agnes's video queue is full. No video was started. Wait 30 seconds and click Create video again."));
            }catch(Exception ignored){}
        }
        return org.springframework.http.ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("message","Agnes is temporarily unavailable. Try again shortly."));
    }
    private final RestClient client=RestClient.create();
    private final ObjectMapper json=new ObjectMapper();
    private String key(){String value=System.getenv("AGNES_API_KEY");if(value==null||value.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Set AGNES_API_KEY on the server");return value;}
    private String base(){return Optional.ofNullable(System.getenv("AGNES_BASE_URL")).filter(s->!s.isBlank()).orElse("https://apihub.agnes-ai.com/v1").replaceAll("/+$","");}
    @GetMapping("/status") @ResponseBody public Map<String,Object> status(){return Map.of("configured",System.getenv("AGNES_API_KEY")!=null&&!System.getenv("AGNES_API_KEY").isBlank());}
    @PostMapping("/answer") @ResponseBody public Map<String,String> answer(@RequestBody Map<String,String> input)throws Exception{
        String prompt=required(input.get("prompt"));
        JsonNode result=post("/chat/completions",Map.of("model",Optional.ofNullable(System.getenv("AGNES_TEXT_MODEL")).filter(s->!s.isBlank()).orElse("agnes-2.5-flash"),"max_tokens",1800,"messages",List.of(Map.of("role","system","content","You are Syntheos's scientific assistant. Answer the question directly. Clearly state uncertainty. Do not invent citations or claim to have searched papers or verified protein designs. This is a direct model answer without literature retrieval."),Map.of("role","user","content",prompt))));
        String text=result.path("choices").path(0).path("message").path("content").asText("");
        if(text.isBlank())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Agnes returned an empty answer");
        return Map.of("text",text,"provider","Agnes","mode","Direct answer · no source screening");
    }
    @PostMapping(value="/vision",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseBody
    public Map<String,String> vision(@RequestParam String prompt,@RequestParam MultipartFile image)throws Exception{
        if(image.isEmpty()||image.getSize()>8_000_000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose an image under 8 MB");
        String mime=Objects.toString(image.getContentType(),"");if(!List.of("image/png","image/jpeg","image/webp").contains(mime))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use PNG, JPEG, or WebP");
        String data="data:"+mime+";base64,"+Base64.getEncoder().encodeToString(image.getBytes());
        Map<String,Object> body=Map.of("model",Optional.ofNullable(System.getenv("AGNES_TEXT_MODEL")).filter(s->!s.isBlank()).orElse("agnes-2.5-flash"),"messages",List.of(Map.of("role","system","content","Analyze the supplied scientific image. Distinguish visible observations from predictions. Do not infer protein stability, binding affinity, or experimental validation from appearance alone."),Map.of("role","user","content",List.of(Map.of("type","text","text",prompt),Map.of("type","image_url","image_url",Map.of("url",data))))));
        JsonNode result=post("/chat/completions",body);return Map.of("text",result.path("choices").path(0).path("message").path("content").asText("No analysis returned"));
    }
    @PostMapping("/image") @ResponseBody public JsonNode image(@RequestBody Map<String,String> input)throws Exception{
        String prompt=required(input.get("prompt"));return post("/images/generations",Map.of("model","agnes-image-2.5-flash","prompt",prompt,"size","1K","extra_body",Map.of("response_format","url")));
    }
    @PostMapping("/video") @ResponseBody public JsonNode video(@RequestBody Map<String,String> input)throws Exception{
        String prompt=required(input.get("prompt"));return post("/videos",Map.of("model","agnes-video-2.5-flash","prompt",prompt,"seconds","4","size","720P","n",1,"mode","text","aspect_ratio","16:9"));
    }
    @GetMapping("/video/{id}") @ResponseBody public JsonNode videoStatus(@PathVariable String id)throws Exception{
        if(!id.matches("[A-Za-z0-9_-]{1,128}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid video ID");
        String url=base().replaceFirst("/v1$","")+"/agnesapi?video_id="+URLEncoder.encode(id,StandardCharsets.UTF_8)+"&model_name=agnes-video-2.5-flash";
        return json.readTree(client.get().uri(URI.create(url)).header("Authorization","Bearer "+key()).retrieve().body(String.class));
    }
    private String required(String prompt){if(prompt==null||prompt.isBlank()||prompt.length()>2000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a prompt under 2,000 characters");return prompt;}
    private JsonNode post(String path,Object body)throws Exception{return json.readTree(client.post().uri(URI.create(base()+path)).header("Authorization","Bearer "+key()).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class));}
}
