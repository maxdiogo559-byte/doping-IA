import "dotenv/config";
import express from "express";
import cors from "cors";
import OpenAI from "openai";
import path from "node:path";
import {fileURLToPath} from "node:url";
const app=express();
app.use(cors({origin:true}));
app.use(express.json({limit:"3mb"}));
const port=Number(process.env.PORT||3001);
const here=path.dirname(fileURLToPath(import.meta.url));
function openai(){if(!process.env.OPENAI_API_KEY)throw new Error("OPENAI_API_KEY não configurada no servidor.");return new OpenAI({apiKey:process.env.OPENAI_API_KEY})}
async function gemini(messages,system){
 if(!process.env.GEMINI_API_KEY)throw new Error("GEMINI_API_KEY não configurada no servidor.");
 const model=process.env.GEMINI_MODEL||"gemini-2.0-flash";
 const response=await fetch("https://generativelanguage.googleapis.com/v1beta/models/"+model+":generateContent",{method:"POST",headers:{"Content-Type":"application/json","x-goog-api-key":process.env.GEMINI_API_KEY},body:JSON.stringify({systemInstruction:{parts:[{text:system}]},contents:messages.map(m=>({role:m.role==="assistant"?"model":"user",parts:[{text:m.content.slice(0,20000)}]}))})});
 const data=await response.json();if(!response.ok)throw new Error(data.error?.message||"Erro na API Gemini.");return data.candidates?.[0]?.content?.parts?.map(p=>p.text||"").join("")||"Sem resposta.";
}
app.get("/api/health",(_req,res)=>res.json({ok:true,providers:{openai:!!process.env.OPENAI_API_KEY,gemini:!!process.env.GEMINI_API_KEY,tavily:!!process.env.TAVILY_API_KEY}}));
app.post("/api/chat",async(req,res)=>{try{
 const {messages=[],provider="gemini",system="Você é Doping AI. Responda em português brasileiro."}=req.body;
 if(!Array.isArray(messages)||!messages.length||!messages.every(m=>m&&["user","assistant"].includes(m.role)&&typeof m.content==="string"))return res.status(400).json({error:"Envie ao menos uma mensagem válida."});
 let answer;
 if(provider==="openai"){const c=await openai().chat.completions.create({model:process.env.OPENAI_MODEL||"gpt-4o-mini",messages:[{role:"system",content:system},...messages.slice(-24).map(m=>({role:m.role,content:m.content.slice(0,20000)}))]});answer=c.choices[0]?.message?.content||"Sem resposta."}
 else answer=await gemini(messages.slice(-24),system);
 res.json({answer});
 }catch(e){res.status(500).json({error:e.message||"Falha ao conversar."})}});
app.post("/api/image",async(req,res)=>{try{const prompt=typeof req.body.prompt==="string"?req.body.prompt.trim():"";if(!prompt)return res.status(400).json({error:"Descreva a imagem."});const r=await openai().images.generate({model:process.env.OPENAI_IMAGE_MODEL||"gpt-image-1",prompt:prompt.slice(0,4000),size:"1024x1024"});const b64=r.data?.[0]?.b64_json;if(!b64)throw new Error("A API não retornou uma imagem.");res.json({image:"data:image/png;base64,"+b64})}catch(e){res.status(500).json({error:e.message||"Falha ao criar imagem."})}});
app.post("/api/research",async(req,res)=>{try{if(!process.env.TAVILY_API_KEY)return res.status(400).json({error:"Configure TAVILY_API_KEY no servidor para pesquisar na web."});const query=typeof req.body.query==="string"?req.body.query.trim().slice(0,400):"";if(!query)return res.status(400).json({error:"Escreva o que deseja pesquisar."});const r=await fetch("https://api.tavily.com/search",{method:"POST",headers:{"Content-Type":"application/json",Authorization:"Bearer "+process.env.TAVILY_API_KEY},body:JSON.stringify({query,search_depth:"basic",max_results:5,include_answer:true})});const d=await r.json();if(!r.ok)throw new Error(d.message||"Erro na pesquisa.");res.json({answer:d.answer||"",results:d.results||[]})}catch(e){res.status(500).json({error:e.message||"Falha na pesquisa."})}});
app.use("/api",(_req,res)=>res.status(404).json({error:"Rota não encontrada."}));
const dist=path.join(here,"..","dist");app.use(express.static(dist));app.get("*",(_req,res)=>res.sendFile(path.join(dist,"index.html")));
app.listen(port,()=>console.log("Doping AI API na porta "+port));
