# K8s 部署（实验）

> 仅用于学习/演示。生产环境：MySQL/ES/Redis 用云托管或 Operator，应用用 CI 构建镜像并推送仓库。

## 1. 构建镜像

```powershell
.\scripts\build.ps1
docker build -t bankrag-app:1.0.0 .
```

如果使用远程集群，先打 tag 并 push 到你的镜像仓库，再改 `app.yaml` 的 `image`。

## 2. 部署

```bash
kubectl apply -f k8s/app.yaml
kubectl apply -f k8s/middleware.yaml

kubectl -n bank-rag get pods -w
kubectl -n bank-rag port-forward svc/bank-rag-app 8090:8090
```

打开 http://127.0.0.1:8090。

> 应用启动时 MySQL/ES 可能还没就绪。可以先 `kubectl -n bank-rag wait --for=condition=ready pod -l app=mysql --timeout=180s`，再滚动重启 app；或给 app 加 initContainer 等待依赖。

## 3. 说明

- `app.yaml`：2 副本 Deployment + Service + ConfigMap + Secret + Ingress + 探针；
- `middleware.yaml`：MySQL/Redis/ES 单副本 StatefulSet/Deployment，PVC 使用默认 StorageClass；
- ES 7.6 用 `script_score` 做向量检索；生产建议 ES 8 kNN 或 Qdrant/Milvus；
- 多副本应用共享同一个 ES 索引和 MySQL，写入用 `chunk_id` 幂等，重复导入不会产生重复切片；
- 真实银行环境还需要：镜像签名、网络策略、Secret 加密、审计、行级权限、数据脱敏网关。
