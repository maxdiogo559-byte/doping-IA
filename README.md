# Doping AI

Assistente de IA em português, com interface React/Vite e suporte a Android via Capacitor.

## IA gratuita sem chave

O modo inicial usa a API clássica pública do Pollinations para conversas, sem pedir chave ou cadastro ao usuário. Esse serviço é gratuito e limitado, pode ficar lento, impor limites ou mudar/descontinuar o endpoint legado. A disponibilidade não é garantida.

As opções Gemini e OpenAI continuam disponíveis apenas quando o administrador configurar as respectivas chaves no servidor. O usuário final não precisa inserir nenhuma chave para usar o modo gratuito.

## Desenvolvimento

- Node.js 20 ou superior
- npm install
- npm run dev

## Android

- npm run build
- npx cap add android
- npx cap sync android
- npx cap open android

O APK de depuração também pode ser compilado pelo workflow GitHub Actions em .github/workflows/android-apk.yml.

## Observações

O chat gratuito não depende do servidor próprio do projeto. Recursos de imagem e pesquisa ainda dependem de configuração de serviços no servidor.
