document.addEventListener('DOMContentLoaded',()=>{
  const panel=document.getElementById('agnesTools'), output=document.getElementById('agnesResult'), prompt=document.getElementById('agnesPrompt'), image=document.getElementById('agnesImage');
  if(!panel)return;
  fetch('/api/agent/agnes/status').then(r=>r.json()).then(s=>{if(!s.configured)output.textContent='Set AGNES_API_KEY on the server to enable these tools.'}).catch(()=>{});
  const showError=async response=>{let message='Agnes request failed';try{const body=await response.json();message=body.detail||body.message||body.error||message}catch{}throw new Error(message)};
  panel.querySelectorAll('[data-agnes]').forEach(button=>button.addEventListener('click',async()=>{
    const kind=button.dataset.agnes, text=prompt.value.trim();if(!text){output.textContent='Enter a prompt first.';return}if(kind==='vision'&&!image.files[0]){output.textContent='Choose an image first.';return}
    button.disabled=true;output.textContent=kind==='video'?'Starting video generation…':'Working…';
    try{
      let response;
      if(kind==='vision'){const data=new FormData();data.append('prompt',text);data.append('image',image.files[0]);response=await fetch('/api/agent/agnes/vision',{method:'POST',body:data})}
      else response=await fetch('/api/agent/agnes/'+kind,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({prompt:text})});
      if(!response.ok)await showError(response);const result=await response.json();output.replaceChildren();
      if(kind==='vision')output.textContent=result.text||'No analysis returned';
      if(kind==='image'){const url=result.data?.[0]?.url;if(!url)throw new Error('No image URL returned');const img=document.createElement('img');img.src=url;img.alt='AI generated illustration';output.append(img)}
      if(kind==='video'){const id=result.video_id||result.id||result.task_id;if(!id)throw new Error('No video job ID returned');output.textContent='Generating video…';for(let n=0;n<36;n++){await new Promise(r=>setTimeout(r,5000));const poll=await fetch('/api/agent/agnes/video/'+encodeURIComponent(id));if(!poll.ok)await showError(poll);const item=await poll.json();if(item.status==='failed')throw new Error('Video generation failed');if(item.status==='completed'){const url=item.url||item.video_url;if(!url)throw new Error('Video completed without URL');const video=document.createElement('video');video.controls=true;video.src=url;output.replaceChildren(video);break}if(n===35)output.textContent='Video is still processing. Job ID: '+id}}
    }catch(error){output.textContent=error.message}finally{button.disabled=false}
  }));
});
