# Doping AI

Aplicativo de assistente de IA com interface web e suporte a Android via Capacitor.

## Requisitos
- Node.js 20 ou superior
- Chaves de API válidas para os provedores de IA escolhidos

## Instalação
```bash
npm install
cp .env.example .env
npm run dev
```

Configure as variáveis do arquivo `.env` com suas próprias chaves. Nunca publique chaves de API no GitHub.

## Android
```bash
npm run build
npx cap add android
npx cap sync android
npx cap open android
```

O APK deve ser compilado pelo Android Studio com JDK 17 e SDK Android instalados.

## Projeto
O código-fonte inclui frontend React/Vite, backend Express e configuração Capacitor.
