FROM eclipse-temurin:21-jre

ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -Dfile.encoding=UTF-8"

WORKDIR /app

COPY target/bank-rag-lab.jar /app/app.jar
COPY etl/output /app/etl/output

EXPOSE 8090

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
