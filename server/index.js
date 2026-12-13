import "dotenv/config";
import express from "express";
import cors from "cors";
import OpenAI from "openai";
import path from "node:path";
import {fileURLToPath} from "node:url";
const app=express();
app.use(cors({origin:true}));
app.use(express.json({limit:"12mb"}));
const port=Number(process.env.PORT||3001);
const here=path.dirname(fileURLToPath(import.meta.url));
function openai(){if(!process.env.OPENAI_API_KEY)throw new Error("OPENAI_API_KEY não configurada no servidor.");return new OpenAI({apiKey:process.env.OPENAI_API_KEY})}
async function gemini(messages,system){
 if(!process.env.GEMINI_API_KEY)throw new Error("GEMINI_API_KEY não configurada no servidor.");
 const model=process.env.GEMINI_MODEL||"gemini-2.0-flash";
 const response=await fetch("https://generativelanguage.googleapis.com/v1beta/models/"+model+":generateContent",{method:"POST",headers:{"Content-Type":"application/json","x-goog-api-key":process.env.GEMINI_API_KEY},body:JSON.stringify({systemInstruction:{parts:[{text:system}]},contents:messages.map(m=>({role:m.role==="assistant"?"model":"user",parts:[{text:m.content.slice(0,20000)}]}))})});
 const data=await response.json();if(!response.ok)throw new Error(data.error?.message||"Erro na API Gemini.");return data.candidates?.[0]?.content?.parts?.map(p=>p.text||"").join("")||"Sem resposta.";
}

async function pollinationsChat(messages,system){
 const controller=new AbortController();const timer=setTimeout(()=>controller.abort(),40000);
 try{
  const r=await fetch("https://text.pollinations.ai/openai",{method:"POST",headers:{"Content-Type":"application/json","Accept":"application/json"},body:JSON.stringify({model:"openai-fast",messages:[{role:"system",content:system},...messages.map(m=>({role:m.role,content:m.content.slice(0,10000)}))],temperature:0.65,max_tokens:1200}),signal:controller.signal});
  const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error?.message||d.message||"Pollinations indisponível.");
  const answer=d.choices?.[0]?.message?.content||d.choices?.[0]?.text;if(!answer)throw Error("Pollinations retornou vazio.");
  return {answer,provider:"Pollinations",model:d.model||"openai-fast"};
 }finally{clearTimeout(timer)}
}
async function hordeChat(messages,system){
 const headers={ "Content-Type":"application/json",apikey:"0000000000","Client-Agent":"DopingAI:2.1:github.com/maxdiogo559-byte/doping-IA" };
 const modelsResponse=await fetch("https://aihorde.net/api/v2/status/models?type=text&chat=true",{headers:{apikey:"0000000000","Client-Agent":headers["Client-Agent"]}});
 if(!modelsResponse.ok)throw Error("AI Horde indisponível.");
 const models=await modelsResponse.json();const available=(Array.isArray(models)?models:[]).filter(x=>(x.count||0)>0&&x.name).sort((a,b)=>(b.count||0)-(a.count||0));
 if(!available.length)throw Error("Sem workers gratuitos no AI Horde.");
 const started=await fetch("https://aihorde.net/api/v2/generate/chat/async",{method:"POST",headers,body:JSON.stringify({model:available[0].name,messages:[{role:"system",content:system},...messages.slice(-12).map(m=>({role:m.role,content:m.content.slice(0,8000)}))],max_tokens:700,temperature:0.65,horde:{slow_workers:true,max_context_length:4096,context_fit:"truncate_oldest"}})});
 const job=await started.json();if(!started.ok||!job.id)throw Error(job.message||"AI Horde recusou a tarefa.");
 const deadline=Date.now()+90000;
 while(Date.now()<deadline){
  await new Promise(r=>setTimeout(r,2200));
  const r=await fetch("https://aihorde.net/api/v2/generate/chat/status/"+job.id,{headers:{apikey:"0000000000","Client-Agent":headers["Client-Agent"]}});
  const s=await r.json();if(!r.ok)throw Error("Falha consultando AI Horde.");
  if(s.faulted)throw Error(s.fault_reason||"AI Horde falhou.");
  if(s.done||s.generations?.length){const answer=s.generations?.[0]?.message?.content||s.generations?.[0]?.text;if(answer)return {answer,provider:"AI Horde",model:s.generations?.[0]?.model||available[0].name};}
 }
 throw Error("AI Horde demorou além do limite.");
}
async function compatibleProvider(name,baseURL,apiKey,model,messages,system){
 const client=new OpenAI({apiKey,baseURL});
 const response=await client.chat.completions.create({model,messages:[{role:"system",content:system},...messages.map(m=>({role:m.role,content:m.content.slice(0,10000)}))],max_tokens:1200,temperature:0.65});
 const answer=response.choices?.[0]?.message?.content;
 if(!answer)throw Error(name+" retornou resposta vazia.");
 return {answer,provider:name,model:response.model||model};
}
const apiMetrics={requests:0,successes:0,failures:0,cacheHits:0,totalLatencyMs:0,providers:{}};
function recordProvider(name,elapsedMs){apiMetrics.successes++;apiMetrics.totalLatencyMs+=elapsedMs;apiMetrics.providers[name]=(apiMetrics.providers[name]||0)+1;}
function withProviderTimeout(promise,name,ms=18000){
 return Promise.race([promise,new Promise((_,reject)=>setTimeout(()=>reject(new Error(name+" excedeu "+ms+" ms.")),ms))]);
}
async function raceChatProviders(messages,system){
 const started=Date.now();let tasks=[withProviderTimeout(pollinationsChat(messages,system),"Pollinations",18000)];
 if(process.env.GEMINI_API_KEY)tasks.push(gemini(messages,system).then(answer=>({answer,provider:"Gemini",model:process.env.GEMINI_MODEL||"gemini-2.0-flash"})));
 if(process.env.OPENAI_API_KEY)tasks.push(openai().chat.completions.create({model:process.env.OPENAI_MODEL||"gpt-4o-mini",messages:[{role:"system",content:system},...messages.map(m=>({role:m.role,content:m.content.slice(0,10000)}))],max_tokens:1200}).then(r=>({answer:r.choices[0]?.message?.content||"",provider:"OpenAI",model:process.env.OPENAI_MODEL||"gpt-4o-mini"})));
 if(process.env.GROQ_API_KEY)tasks.push(new OpenAI({apiKey:process.env.GROQ_API_KEY,baseURL:"https://api.groq.com/openai/v1"}).chat.completions.create({model:process.env.GROQ_MODEL||"llama-3.3-70b-versatile",messages:[{role:"system",content:system},...messages.map(m=>({role:m.role,content:m.content.slice(0,10000)}))],max_tokens:1200}).then(r=>({answer:r.choices[0]?.message?.content||"",provider:"Groq",model:process.env.GROQ_MODEL||"llama-3.3-70b-versatile"})));
 if(process.env.OPENROUTER_API_KEY)tasks.push(new OpenAI({apiKey:process.env.OPENROUTER_API_KEY,baseURL:"https://openrouter.ai/api/v1"}).chat.completions.create({model:process.env.OPENROUTER_MODEL||"openai/gpt-4o-mini",messages:[{role:"system",content:system},...messages.map(m=>({role:m.role,content:m.content.slice(0,10000)}))],max_tokens:1200}).then(r=>({answer:r.choices[0]?.message?.content||"",provider:"OpenRouter",model:process.env.OPENROUTER_MODEL||"openai/gpt-4o-mini"})));
 const optionalProviders=[
  ["Cerebras","https://api.cerebras.ai/v1",process.env.CEREBRAS_API_KEY,process.env.CEREBRAS_MODEL||"llama-3.3-70b"],
  ["SambaNova","https://api.sambanova.ai/v1",process.env.SAMBANOVA_API_KEY,process.env.SAMBANOVA_MODEL||"Meta-Llama-3.3-70B-Instruct"],
  ["Together AI","https://api.together.xyz/v1",process.env.TOGETHER_API_KEY,process.env.TOGETHER_MODEL||"meta-llama/Llama-3.3-70B-Instruct-Turbo"],
  ["DeepInfra","https://api.deepinfra.com/v1/openai",process.env.DEEPINFRA_API_KEY,process.env.DEEPINFRA_MODEL||"meta-llama/Llama-3.3-70B-Instruct"],
  ["Fireworks","https://api.fireworks.ai/inference/v1",process.env.FIREWORKS_API_KEY,process.env.FIREWORKS_MODEL||"accounts/fireworks/models/llama-v3p3-70b-instruct"],
  ["NVIDIA NIM","https://integrate.api.nvidia.com/v1",process.env.NVIDIA_API_KEY,process.env.NVIDIA_MODEL||"meta/llama-3.3-70b-instruct"],
  ["Hugging Face","https://router.huggingface.co/v1",process.env.HF_TOKEN,process.env.HF_MODEL||"meta-llama/Llama-3.3-70B-Instruct"],
  ["Mistral","https://api.mistral.ai/v1",process.env.MISTRAL_API_KEY,process.env.MISTRAL_MODEL||"mistral-small-latest"],
  ["Novita","https://api.novita.ai/v3/openai",process.env.NOVITA_API_KEY,process.env.NOVITA_MODEL||"meta-llama/llama-3.3-70b-instruct"]
 ];
 for(const [name,url,key,model] of optionalProviders)if(key)tasks.push(compatibleProvider(name,url,key,model,messages,system));


 tasks=tasks.map(task=>task.then(result=>{if(!result.answer)throw Error("Provedor retornou resposta vazia.");return result;}));
 try{
  const winner=await Promise.any(tasks);
  const elapsedMs=Date.now()-started;
  recordProvider(winner.provider||"desconhecido",elapsedMs);
  return {...winner,elapsedMs,parallel:true};
 }catch(e){
  const reasons=e.errors?.map(x=>x.message).filter(Boolean)||[];
  // AI Horde fica como contingência: a fila pública pode levar mais tempo e não deve atrasar a primeira resposta.
  try{
   const fallback=await hordeChat(messages,system);
   const elapsedMs=Date.now()-started;
   recordProvider(fallback.provider||"AI Horde",elapsedMs);
   return {...fallback,elapsedMs,parallel:false,fallback:true};
  }catch(hordeError){
   apiMetrics.failures++;
   throw Error("Provedores rápidos indisponíveis. "+reasons.slice(0,2).join(" | ")+" | Contingência: "+(hordeError.message||"indisponível"));
  }
 }
}

app.get("/api/health",(_req,res)=>{
 const configured=[
 ["Gemini",!!process.env.GEMINI_API_KEY],["OpenAI",!!process.env.OPENAI_API_KEY],["Groq",!!process.env.GROQ_API_KEY],["OpenRouter",!!process.env.OPENROUTER_API_KEY],
 ["Cerebras",!!process.env.CEREBRAS_API_KEY],["SambaNova",!!process.env.SAMBANOVA_API_KEY],["Together AI",!!process.env.TOGETHER_API_KEY],["DeepInfra",!!process.env.DEEPINFRA_API_KEY],
 ["Fireworks",!!process.env.FIREWORKS_API_KEY],["NVIDIA NIM",!!process.env.NVIDIA_API_KEY],["Hugging Face",!!process.env.HF_TOKEN],["Mistral",!!process.env.MISTRAL_API_KEY],["Novita",!!process.env.NOVITA_API_KEY]
 ].filter(x=>x[1]).map(x=>x[0]);
 res.json({ok:true,service:"Doping AI API",status:"online",uptimeSeconds:Math.floor(process.uptime()),node:process.version,providers:{freeAI:true,publicAI:["Pollinations","AI Horde"],configuredAI:configured,freeImages:true,freeSearch:true,pdf:true,vision:!!process.env.POLLINATIONS_API_KEY,openai:!!process.env.OPENAI_API_KEY,gemini:!!process.env.GEMINI_API_KEY,tavily:!!process.env.TAVILY_API_KEY},connectors:{googleDrive:!!(process.env.GOOGLE_CLIENT_ID&&process.env.GOOGLE_CLIENT_SECRET),notion:!!(process.env.NOTION_CLIENT_ID&&process.env.NOTION_CLIENT_SECRET),github:!!(process.env.GITHUB_CLIENT_ID&&process.env.GITHUB_CLIENT_SECRET)}});
});
app.get("/api/ready",(_req,res)=>res.status(200).json({ready:true,service:"Doping AI API",timestamp:new Date().toISOString()}));
app.get("/api/metrics",(_req,res)=>res.json({service:"Doping AI API",uptimeSeconds:Math.floor(process.uptime()),requests:apiMetrics.requests,successes:apiMetrics.successes,failures:apiMetrics.failures,averageLatencyMs:apiMetrics.successes?Math.round(apiMetrics.totalLatencyMs/apiMetrics.successes):null,providers:apiMetrics.providers}));

app.post("/api/chat",async(req,res)=>{apiMetrics.requests++;const requestStarted=Date.now();try{
 const {messages=[],provider="pollinations",system="Você é Doping AI. Responda em português brasileiro."}=req.body;
 if(!Array.isArray(messages)||!messages.length||!messages.every(m=>m&&["user","assistant"].includes(m.role)&&typeof m.content==="string"))return res.status(400).json({error:"Envie ao menos uma mensagem válida."});
 if(provider==="openai"){const c=await openai().chat.completions.create({model:process.env.OPENAI_MODEL||"gpt-4o-mini",messages:[{role:"system",content:system},...messages.slice(-24).map(m=>({role:m.role,content:m.content.slice(0,12000)}))]});return res.json({answer:c.choices[0]?.message?.content||"Sem resposta."})}
 if(provider==="gemini")return res.json({answer:await gemini(messages.slice(-24),system)});
 // Dispara os provedores simultaneamente e devolve o primeiro resultado válido.
 if(provider==="pollinations")return res.json(await raceChatProviders(messages.slice(-16),system));
 const headers={"Content-Type":"application/json",apikey:"0000000000","Client-Agent":"DopingAI:1.0:github.com/maxdiogo559-byte/doping-IA"};
 const mr=await fetch("https://aihorde.net/api/v2/status/models?type=text&chat=true",{headers:{apikey:"0000000000","Client-Agent":"DopingAI:1.0:github.com/maxdiogo559-byte/doping-IA"}});
 if(!mr.ok)throw Error("A IA gratuita está indisponível no momento.");
 const ml=await mr.json();const models=(Array.isArray(ml)?ml:[]).filter(x=>(x.count||0)>0&&x.name).sort((a,b)=>(b.count||0)-(a.count||0));
 if(!models.length)throw Error("Não há computadores gratuitos disponíveis agora. Tente novamente mais tarde.");
 const payload={model:models[0].name,messages:[{role:"system",content:system},...messages.slice(-12).map(m=>({role:m.role,content:m.content.slice(0,8000)}))],max_tokens:700,temperature:0.7,horde:{slow_workers:true,max_context_length:4096,context_fit:"truncate_oldest"}};
 const sr=await fetch("https://aihorde.net/api/v2/generate/chat/async",{method:"POST",headers,body:JSON.stringify(payload)});const job=await sr.json();if(!sr.ok||!job.id)throw Error(job.message||"A fila gratuita recusou a solicitação.");
 const until=Date.now()+150000;while(Date.now()<until){await new Promise(r=>setTimeout(r,2500));const rr=await fetch("https://aihorde.net/api/v2/generate/chat/status/"+job.id,{headers:{apikey:"0000000000","Client-Agent":"DopingAI:1.0:github.com/maxdiogo559-byte/doping-IA"}});const st=await rr.json();if(!rr.ok)throw Error("Não foi possível consultar a fila da IA.");if(st.faulted)throw Error(st.fault_reason||"O serviço gratuito não conseguiu processar a resposta.");if(st.done||st.generations?.length){const answer=st.generations?.[0]?.message?.content||st.generations?.[0]?.text;if(answer)return res.json({answer,model:st.generations?.[0]?.model||models[0].name});}}
 throw Error("A fila gratuita está muito cheia. Tente novamente em alguns minutos.");
 }catch(e){apiMetrics.failures++;res.status(502).json({error:e.message||"Falha ao conversar com a IA gratuita.",requestDurationMs:Date.now()-requestStarted})}});

app.post("/api/vision",async(req,res)=>{try{
 const {image,prompt="Descreva esta imagem em português brasileiro."}=req.body||{};
 if(typeof image!=="string"||!/^data:image\/(png|jpeg|webp|gif);base64,/i.test(image))return res.status(400).json({error:"Envie uma imagem PNG, JPG, WEBP ou GIF válida."});
 if(image.length>7*1024*1024)return res.status(413).json({error:"A imagem é muito grande. Limite: 5 MB."});
 const question=String(prompt||"Analise esta imagem.").slice(0,3000);
 // The authenticated catalog supports multimodal image input. Keep credentials server-side.
 if(process.env.POLLINATIONS_API_KEY){
  const response=await fetch("https://gen.pollinations.ai/v1/chat/completions",{method:"POST",headers:{"Content-Type":"application/json","Authorization":"Bearer "+process.env.POLLINATIONS_API_KEY},body:JSON.stringify({model:process.env.VISION_MODEL||"google/gemini-3.7-flash",messages:[{role:"user",content:[{type:"text",text:question+" Responda sempre em português brasileiro."},{type:"image_url",image_url:{url:image,detail:"high"}}]}],max_tokens:1400})});
  const data=await response.json().catch(()=>({}));if(!response.ok)throw new Error(data.error?.message||"O modelo de visão não conseguiu analisar a imagem.");
  const answer=data.choices?.[0]?.message?.content;if(answer)return res.json({answer,model:data.model});
 }
 // Legacy public endpoint fallback. Availability/capabilities are provider-controlled.
 const legacy=await fetch("https://text.pollinations.ai/openai",{method:"POST",headers:{"Content-Type":"application/json","Accept":"application/json"},body:JSON.stringify({model:"openai",messages:[{role:"user",content:[{type:"text",text:question+" Responda em português brasileiro."},{type:"image_url",image_url:{url:image}}]}],max_tokens:1200})});
 const data=await legacy.json().catch(()=>({}));const answer=data.choices?.[0]?.message?.content;
 if(!legacy.ok||!answer)throw new Error("O serviço gratuito atual não aceitou análise de imagem. Para ativar visão confiável, configure POLLINATIONS_API_KEY no servidor (a chave fica protegida e não aparece no aplicativo).");
 res.json({answer});
 }catch(e){res.status(502).json({error:e.message||"Falha ao analisar imagem."})}});

app.post("/api/image",async(req,res)=>{try{
 const prompt=typeof req.body.prompt==="string"?req.body.prompt.trim():"";if(!prompt)return res.status(400).json({error:"Descreva a imagem."});
 const styles={"Nenhum":"","Foto realista":"photorealistic, highly detailed","Aquarela":"watercolor painting","Desenho 3D":"3d render","Pixel art":"pixel art"};
 const ratios={"1:1":[512,512],"16:9":[768,432],"9:16":[432,768]};
 const ratio=ratios[req.body.ratio]||ratios["1:1"];const scale=req.body.scale===2?2:1;const steps=[15,25,35,50].includes(Number(req.body.steps))?Number(req.body.steps):25;
 const finalPrompt=[prompt,styles[req.body.style]||""].filter(Boolean).join(", ").slice(0,1500);
 const headers={"Content-Type":"application/json",apikey:"0000000000","Client-Agent":"DopingAI:1.0:github.com/maxdiogo559-byte/doping-IA"};
 const sr=await fetch("https://aihorde.net/api/v2/generate/async",{method:"POST",headers,body:JSON.stringify({prompt:finalPrompt,params:{width:ratio[0]*scale,height:ratio[1]*scale,steps,n:1,cfg_scale:7,sampler_name:"k_euler"},nsfw:false,censor_nsfw:true,r2:true,shared:false,slow_workers:true})});const job=await sr.json();if(!sr.ok||!job.id)throw Error(job.message||"A fila de imagens gratuitas está ocupada.");
 const until=Date.now()+240000;while(Date.now()<until){await new Promise(r=>setTimeout(r,3000));const cr=await fetch("https://aihorde.net/api/v2/generate/check/"+job.id,{headers:{apikey:"0000000000","Client-Agent":"DopingAI:1.0:github.com/maxdiogo559-byte/doping-IA"}});const ck=await cr.json();if(!cr.ok)throw Error("Não foi possível consultar a geração.");if(ck.faulted)throw Error("O serviço gratuito não conseguiu gerar esta imagem.");if(ck.done){const rr=await fetch("https://aihorde.net/api/v2/generate/status/"+job.id,{headers:{apikey:"0000000000","Client-Agent":"DopingAI:1.0:github.com/maxdiogo559-byte/doping-IA"}});const st=await rr.json();const url=st.generations?.[0]?.img;if(url)return res.json({image:url});throw Error("A geração terminou sem retornar uma imagem.");}}
 throw Error("A fila de imagens está demorando. Tente novamente mais tarde.");
 }catch(e){res.status(502).json({error:e.message||"Falha ao criar imagem."})}});

async function searchDuckDuckGo(query){
 const r=await fetch("https://html.duckduckgo.com/html/?q="+encodeURIComponent(query),{headers:{"User-Agent":"Mozilla/5.0 DopingAI/2.1"}});
 if(!r.ok)throw Error("DuckDuckGo indisponível.");
 const html=await r.text();
 const clean=s=>s.replace(/<[^>]*>/g," ").replace(/&amp;/g,"&").replace(/&quot;/g,'"').replace(/&#x27;|&#39;/g,"'").replace(/&lt;/g,"<").replace(/&gt;/g,">").replace(/\s+/g," ").trim();
 return [...html.matchAll(/<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>[\s\S]*?<a[^>]*class="result__snippet"[^>]*>([\s\S]*?)<\/a>/gi)].slice(0,6).map(m=>{let url=m[1];try{url=new URL(url,"https://duckduckgo.com").searchParams.get("uddg")||url}catch{}return {url,title:clean(m[2]),content:clean(m[3]),source:"DuckDuckGo"}});
}
async function searchWikipedia(query){
 const url="https://pt.wikipedia.org/w/api.php?action=query&list=search&srsearch="+encodeURIComponent(query)+"&format=json&utf8=1&srlimit=5";
 const r=await fetch(url,{headers:{"User-Agent":"DopingAI/2.1 (research assistant)"}});
 if(!r.ok)throw Error("Wikipedia indisponível.");
 const d=await r.json();return (d.query?.search||[]).map(x=>({url:"https://pt.wikipedia.org/?curid="+x.pageid,title:x.title,content:x.snippet.replace(/<[^>]*>/g,"").replace(/&quot;/g,'"').replace(/&amp;/g,"&"),source:"Wikipedia"}));
}
async function searchTavily(query){
 if(!process.env.TAVILY_API_KEY)throw Error("Tavily não configurado.");
 const r=await fetch("https://api.tavily.com/search",{method:"POST",headers:{"Content-Type":"application/json",Authorization:"Bearer "+process.env.TAVILY_API_KEY},body:JSON.stringify({query,search_depth:"basic",max_results:6,include_answer:true})});
 const d=await r.json();if(!r.ok)throw Error(d.message||"Tavily indisponível.");
 return {answer:d.answer||"",results:(d.results||[]).map(x=>({...x,source:"Tavily"}))};
}
app.post("/api/research",async(req,res)=>{try{
 const query=typeof req.body.query==="string"?req.body.query.trim().slice(0,400):"";if(!query)return res.status(400).json({error:"Escreva o que deseja pesquisar."});
 const started=Date.now();
 const settled=await Promise.allSettled([searchDuckDuckGo(query),searchWikipedia(query),searchTavily(query)]);
 const results=[];let tavilyAnswer="";
 for(const item of settled){if(item.status!=="fulfilled")continue;const value=item.value;if(Array.isArray(value))results.push(...value);else{tavilyAnswer=value.answer||"";results.push(...value.results);}}
 const unique=[...new Map(results.filter(x=>x.url&&x.title).map(x=>[x.url,x])).values()].slice(0,12);
 if(!unique.length)throw Error("Os mecanismos de pesquisa não retornaram resultados. Tente novamente.");
 let answer=tavilyAnswer;
 try{
  const context=unique.map((x,i)=>"["+String(i+1)+"] "+x.title+" — "+x.content+" (Fonte: "+x.source+", "+x.url+")").join("\n");
  const synthesized=await raceChatProviders([{role:"user",content:"Pesquise e responda em português brasileiro à pergunta: "+query+"\nUse somente os resultados abaixo, compare fontes, indique incertezas e cite as fontes pelos números [1], [2] etc.\n\n"+context}], "Você é um assistente de pesquisa. Não invente fatos nem fontes. Inclua citações numéricas [n] junto às afirmações.");
  answer=synthesized.answer;
 }catch(e){if(!answer)answer="Encontrei resultados em mecanismos independentes. Leia os trechos e abra as fontes abaixo para conferir.";}
 res.json({answer,results:unique,engines:settled.map((x,i)=>({name:["DuckDuckGo","Wikipedia","Tavily"][i],ok:x.status==="fulfilled"})),elapsedMs:Date.now()-started});
 }catch(e){res.status(502).json({error:e.message||"Falha na pesquisa."})}});
app.use("/api",(_req,res)=>res.status(404).json({error:"Rota não encontrada."}));
const dist=path.join(here,"..","dist");app.use(express.static(dist));app.get("*",(_req,res)=>res.sendFile(path.join(dist,"index.html")));
app.listen(port,"0.0.0.0",()=>console.log("Doping AI API na porta "+port));
