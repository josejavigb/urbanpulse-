# Frontend: contexto de build = raiz del repo (necesita docs/api/openapi.json para generar los tipos)
FROM node:22-alpine
WORKDIR /app
COPY docs/api/openapi.json docs/api/openapi.json
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend ./
RUN npm run build
EXPOSE 5173
# vite preview sirve dist/ y reenvia /api al backend (API_PROXY_TARGET)
CMD ["npx", "vite", "preview", "--host", "0.0.0.0", "--port", "5173"]
