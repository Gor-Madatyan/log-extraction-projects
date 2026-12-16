# openapi-generator: survey

Size, tests and log statements per module of the pinned upstream commit, as measured by
[tools/count-size.py](../../tools/count-size.py), and the modules chosen from it
([survey, step 2a](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## 1. Measurement

Upstream commit `16ca4215876e9960d21528de5aca88890f27743c` ([upstream.env](upstream.env)), checked
out in `work/openapi-generator/src`. From the repository root:

```bash
mkdir -p data/openapi-generator && python3 tools/count-size.py --json data/openapi-generator/count-size.json openapi-generator
```

## 2. Size per module

The tool's table, from `data/openapi-generator/count-size.json`. The columns are defined in the
header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `modules/openapi-generator` | 138.9 | 924 | 6.7 | 95.4 | 3 | 598 | 396 | 4029 |
| `modules/openapi-generator-cli` | 2.0 | 17 | 8.4 | 0.7 | 0 | 17 | 6 | 49 |
| `modules/openapi-generator-core` | 2.2 | 3 | 1.3 | 0.4 | 0 | 43 | 7 | 17 |
| `modules/openapi-generator-gradle-plugin` | 1.4 | 23 | 16.1 | 2.7 | 0 | 11 | 16 | 84 |
| `modules/openapi-generator-maven-plugin` | 1.1 | 12 | 11.3 | 0.5 | 0 | 3 | 5 | 0 |
| `modules/openapi-generator-maven-plugin/src/test/resources/default` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `modules/openapi-generator-mill-plugin/example` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `modules/openapi-generator-online` | 0.8 | 13 | 15.4 | 0.4 | 0 | 18 | 3 | 20 |
| `samples/client/echo_api/java/apache-httpclient` | 4.8 | 0 | 0.0 | 0.8 | 0 | 38 | 21 | 91 |
| `samples/client/echo_api/java/feign-gson` | 2.5 | 0 | 0.0 | 0.6 | 0 | 49 | 19 | 90 |
| `samples/client/echo_api/java/native` | 5.9 | 0 | 0.0 | 0.9 | 0 | 43 | 23 | 100 |
| `samples/client/echo_api/java/okhttp-gson` | 6.0 | 0 | 0.0 | 0.7 | 0 | 61 | 21 | 85 |
| `samples/client/echo_api/java/okhttp-gson-user-defined-templates` | 4.7 | 0 | 0.0 | 0.3 | 0 | 47 | 9 | 53 |
| `samples/client/echo_api/java/restclient` | 3.5 | 0 | 0.0 | 0.5 | 0 | 37 | 18 | 75 |
| `samples/client/echo_api/java/resteasy` | 3.2 | 0 | 0.0 | 0.6 | 0 | 37 | 20 | 75 |
| `samples/client/echo_api/java/resttemplate` | 3.2 | 8 | 2.5 | 0.6 | 0 | 35 | 19 | 77 |
| `samples/client/echo_api/kotlin-jvm-okhttp` | 2.0 | 0 | 0.0 | 0.4 | 0 | 44 | 17 | 0 |
| `samples/client/echo_api/kotlin-jvm-okhttp-multipart-json` | 0.6 | 0 | 0.0 | 0.1 | 0 | 21 | 4 | 0 |
| `samples/client/echo_api/kotlin-jvm-spring-3-restclient` | 1.3 | 0 | 0.0 | 0.4 | 0 | 26 | 17 | 0 |
| `samples/client/echo_api/kotlin-jvm-spring-3-webclient` | 1.3 | 0 | 0.0 | 0.3 | 0 | 26 | 15 | 0 |
| `samples/client/echo_api/kotlin-model-prefix-type-mappings` | 0.8 | 0 | 0.0 | 0.3 | 0 | 35 | 15 | 0 |
| `samples/client/others/java/jersey2-oneOf-Mixed` | 1.6 | 0 | 0.0 | 0.0 | 0 | 23 | 2 | 2 |
| `samples/client/others/java/jersey2-oneOf-duplicates` | 1.6 | 0 | 0.0 | 0.0 | 0 | 23 | 2 | 2 |
| `samples/client/others/java/native-oneOf-array` | 2.4 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 16 |
| `samples/client/others/java/okhttp-gson-oneOf` | 2.1 | 0 | 0.0 | 0.0 | 0 | 27 | 2 | 2 |
| `samples/client/others/java/okhttp-gson-oneOf-array` | 2.3 | 0 | 0.0 | 0.0 | 0 | 29 | 3 | 4 |
| `samples/client/others/java/okhttp-gson-streaming` | 2.5 | 0 | 0.0 | 0.1 | 0 | 32 | 3 | 9 |
| `samples/client/others/java/restclient-enum-in-multipart` | 1.1 | 0 | 0.0 | 0.1 | 0 | 18 | 4 | 5 |
| `samples/client/others/java/restclient-jackson-default-impl` | 1.6 | 0 | 0.0 | 0.2 | 0 | 24 | 10 | 15 |
| `samples/client/others/java/restclient-sealedInterface` | 3.0 | 0 | 0.0 | 0.6 | 0 | 37 | 23 | 98 |
| `samples/client/others/java/restclient-useAbstractionForFiles` | 1.0 | 0 | 0.0 | 0.0 | 0 | 15 | 1 | 1 |
| `samples/client/others/java/resttemplate-list-schema-validation` | 1.0 | 8 | 8.1 | 0.0 | 0 | 16 | 2 | 4 |
| `samples/client/others/java/resttemplate-useAbstractionForFiles` | 0.9 | 8 | 9.0 | 0.0 | 0 | 15 | 1 | 1 |
| `samples/client/others/java/webclient-sealedInterface` | 2.7 | 0 | 0.0 | 0.6 | 0 | 37 | 23 | 98 |
| `samples/client/others/java/webclient-sealedInterface_3_1` | 2.9 | 0 | 0.0 | 0.6 | 0 | 37 | 23 | 98 |
| `samples/client/others/java/webclient-useAbstractionForFiles` | 0.9 | 0 | 0.0 | 0.0 | 0 | 15 | 1 | 1 |
| `samples/client/others/kotlin-integer-enum` | 0.7 | 0 | 0.0 | 0.1 | 0 | 27 | 4 | 0 |
| `samples/client/others/kotlin-jvm-okhttp-non-ascii-headers` | 1.7 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 0 |
| `samples/client/others/kotlin-jvm-okhttp-parameter-tests` | 0.7 | 0 | 0.0 | 0.0 | 0 | 27 | 1 | 0 |
| `samples/client/others/kotlin-jvm-okhttp-path-comments` | 0.7 | 0 | 0.0 | 0.0 | 0 | 25 | 2 | 0 |
| `samples/client/others/kotlin-jvm-spring-3-restclient-nullable-return` | 0.2 | 0 | 0.0 | 0.1 | 0 | 7 | 3 | 0 |
| `samples/client/others/kotlin-oneOf-anyOf-kotlinx-serialization` | 1.0 | 0 | 0.0 | 0.2 | 0 | 49 | 9 | 0 |
| `samples/client/others/kotlin-oneOf-anyOf-kotlinx-serialization-explicitApi` | 1.0 | 0 | 0.0 | 0.3 | 0 | 49 | 9 | 0 |
| `samples/client/others/kotlin-oneOf-anyOf-kotlinx-serialization-nonPublicApi` | 1.0 | 0 | 0.0 | 0.3 | 0 | 49 | 9 | 0 |
| `samples/client/others/kotlin-oneOf-discriminator-kotlinx-serialization` | 0.6 | 0 | 0.0 | 0.1 | 0 | 31 | 5 | 0 |
| `samples/client/others/kotlin-oneof-jackson-default-impl` | 0.4 | 0 | 0.0 | 0.3 | 0 | 18 | 10 | 0 |
| `samples/client/petstore/android/httpclient` | 1.7 | 0 | 0.0 | 0.0 | 0 | 16 | 0 | 0 |
| `samples/client/petstore/android/volley` | 3.2 | 0 | 0.0 | 0.0 | 0 | 23 | 0 | 0 |
| `samples/client/petstore/java-helidon-client/v3/mp` | 3.2 | 0 | 0.0 | 1.4 | 0 | 71 | 57 | 230 |
| `samples/client/petstore/java-helidon-client/v3/se` | 4.3 | 0 | 0.0 | 1.5 | 0 | 81 | 57 | 230 |
| `samples/client/petstore/java-helidon-client/v4/mp` | 3.2 | 0 | 0.0 | 1.4 | 0 | 71 | 57 | 230 |
| `samples/client/petstore/java-helidon-client/v4/se` | 4.3 | 0 | 0.0 | 1.5 | 0 | 81 | 57 | 230 |
| `samples/client/petstore/java-micronaut-client` | 6.0 | 0 | 0.0 | 0.0 | 0 | 65 | 0 | 0 |
| `samples/client/petstore/java/apache-httpclient` | 12.6 | 0 | 0.0 | 2.0 | 0 | 97 | 68 | 293 |
| `samples/client/petstore/java/apache-httpclient-jackson3` | 1.8 | 0 | 0.0 | 0.1 | 0 | 23 | 4 | 14 |
| `samples/client/petstore/java/feign` | 7.1 | 0 | 0.0 | 1.6 | 0 | 97 | 59 | 241 |
| `samples/client/petstore/java/feign-hc5` | 7.1 | 0 | 0.0 | 1.5 | 0 | 97 | 57 | 238 |
| `samples/client/petstore/java/feign-no-nullable` | 7.5 | 0 | 0.0 | 1.6 | 0 | 95 | 52 | 249 |
| `samples/client/petstore/java/google-api-client` | 9.8 | 0 | 0.0 | 1.5 | 0 | 83 | 51 | 240 |
| `samples/client/petstore/java/jersey2-java8` | 8.5 | 0 | 0.0 | 2.0 | 0 | 83 | 58 | 267 |
| `samples/client/petstore/java/jersey2-java8-localdatetime` | 8.5 | 0 | 0.0 | 1.5 | 0 | 83 | 51 | 240 |
| `samples/client/petstore/java/jersey3` | 12.5 | 0 | 0.0 | 3.0 | 0 | 141 | 91 | 361 |
| `samples/client/petstore/java/jersey3-jackson3` | 2.1 | 0 | 0.0 | 0.1 | 0 | 26 | 4 | 14 |
| `samples/client/petstore/java/jersey3-oneOf` | 1.7 | 0 | 0.0 | 0.1 | 0 | 24 | 3 | 5 |
| `samples/client/petstore/java/microprofile-oneof-interface` | 0.5 | 0 | 0.0 | 0.1 | 0 | 11 | 6 | 13 |
| `samples/client/petstore/java/microprofile-oneof-sealed` | 0.5 | 0 | 0.0 | 0.1 | 0 | 11 | 6 | 13 |
| `samples/client/petstore/java/microprofile-rest-client` | 4.9 | 0 | 0.0 | 1.4 | 0 | 101 | 57 | 230 |
| `samples/client/petstore/java/microprofile-rest-client-3.0` | 5.1 | 0 | 0.0 | 1.3 | 0 | 101 | 57 | 230 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-jackson` | 5.1 | 0 | 0.0 | 1.6 | 0 | 72 | 57 | 230 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-jackson-ignore-case` | 0.3 | 0 | 0.0 | 0.1 | 0 | 9 | 4 | 6 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-jackson-mutiny` | 1.1 | 0 | 0.0 | 0.3 | 0 | 16 | 9 | 53 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-jackson-with-xml` | 1.3 | 0 | 0.0 | 0.3 | 0 | 16 | 9 | 53 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-jackson3` | 0.5 | 0 | 0.0 | 0.1 | 0 | 10 | 4 | 14 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-jspecify` | 0.8 | 0 | 0.0 | 0.2 | 0 | 13 | 7 | 29 |
| `samples/client/petstore/java/microprofile-rest-client-3.0-mutiny` | 0.9 | 0 | 0.0 | 0.3 | 0 | 17 | 9 | 53 |
| `samples/client/petstore/java/microprofile-rest-client-mutiny` | 0.9 | 0 | 0.0 | 0.3 | 0 | 17 | 9 | 53 |
| `samples/client/petstore/java/microprofile-rest-client-outer-enum` | 0.3 | 0 | 0.0 | 0.1 | 0 | 8 | 4 | 11 |
| `samples/client/petstore/java/microprofile-rest-client-with-useSingleRequestParameter` | 1.1 | 0 | 0.0 | 0.3 | 0 | 29 | 9 | 53 |
| `samples/client/petstore/java/native` | 20.8 | 0 | 0.0 | 2.5 | 0 | 218 | 89 | 335 |
| `samples/client/petstore/java/native-async` | 18.9 | 0 | 0.0 | 2.4 | 0 | 153 | 88 | 332 |
| `samples/client/petstore/java/native-jackson3` | 18.3 | 0 | 0.0 | 2.3 | 0 | 201 | 85 | 326 |
| `samples/client/petstore/java/native-jackson3-jspecify` | 2.5 | 0 | 0.0 | 0.2 | 0 | 28 | 7 | 27 |
| `samples/client/petstore/java/native-jakarta` | 3.7 | 0 | 0.0 | 0.3 | 0 | 27 | 9 | 53 |
| `samples/client/petstore/java/native-useGzipFeature` | 1.5 | 0 | 0.0 | 0.1 | 0 | 20 | 4 | 14 |
| `samples/client/petstore/java/native/test-regenerated` | 3.5 | 0 | 0.0 | 0.3 | 0 | 24 | 9 | 53 |
| `samples/client/petstore/java/native/test-regenerated-fixed` | 3.5 | 0 | 0.0 | 0.3 | 0 | 24 | 9 | 53 |
| `samples/client/petstore/java/native/test-regenerated-fixed2` | 3.5 | 0 | 0.0 | 0.3 | 0 | 24 | 9 | 53 |
| `samples/client/petstore/java/native/test-regenerated-fixed3` | 3.5 | 0 | 0.0 | 0.3 | 0 | 24 | 9 | 53 |
| `samples/client/petstore/java/okhttp` | 30.5 | 0 | 0.0 | 3.8 | 0 | 299 | 133 | 560 |
| `samples/client/petstore/java/okhttp-group-parameter` | 4.4 | 0 | 0.0 | 0.2 | 0 | 54 | 7 | 41 |
| `samples/client/petstore/java/okhttp-gson` | 30.5 | 0 | 0.0 | 4.8 | 2 | 297 | 131 | 555 |
| `samples/client/petstore/java/okhttp-gson-3.1` | 10.1 | 0 | 0.0 | 1.2 | 1 | 94 | 36 | 119 |
| `samples/client/petstore/java/okhttp-gson-3.1-duplicated-operationid` | 2.3 | 0 | 0.0 | 0.0 | 0 | 30 | 2 | 2 |
| `samples/client/petstore/java/okhttp-gson-awsv4signature` | 5.1 | 0 | 0.0 | 0.3 | 0 | 48 | 9 | 53 |
| `samples/client/petstore/java/okhttp-gson-dynamicOperations` | 13.7 | 0 | 0.0 | 2.5 | 1 | 144 | 59 | 282 |
| `samples/client/petstore/java/okhttp-gson-group-parameter` | 4.4 | 0 | 0.0 | 0.3 | 0 | 52 | 7 | 41 |
| `samples/client/petstore/java/okhttp-gson-nullable-required` | 5.7 | 0 | 0.0 | 0.4 | 0 | 55 | 11 | 67 |
| `samples/client/petstore/java/okhttp-gson-parcelableModel` | 14.4 | 0 | 0.0 | 1.6 | 0 | 143 | 51 | 240 |
| `samples/client/petstore/java/okhttp-gson-swagger1` | 5.0 | 0 | 0.0 | 0.3 | 0 | 45 | 7 | 53 |
| `samples/client/petstore/java/okhttp-gson-swagger2` | 5.1 | 0 | 0.0 | 0.3 | 0 | 47 | 9 | 53 |
| `samples/client/petstore/java/rest-assured` | 7.4 | 0 | 0.0 | 1.9 | 0 | 124 | 51 | 260 |
| `samples/client/petstore/java/rest-assured-jackson` | 8.0 | 0 | 0.0 | 1.8 | 0 | 109 | 51 | 260 |
| `samples/client/petstore/java/rest-assured-jackson3` | 0.7 | 0 | 0.0 | 0.1 | 0 | 15 | 4 | 15 |
| `samples/client/petstore/java/restclient` | 8.2 | 0 | 0.0 | 1.7 | 0 | 83 | 59 | 236 |
| `samples/client/petstore/java/restclient-nullable-arrays` | 1.1 | 0 | 0.0 | 0.1 | 0 | 16 | 2 | 7 |
| `samples/client/petstore/java/restclient-springBoot4-jackson2` | 1.4 | 0 | 0.0 | 0.1 | 0 | 21 | 4 | 14 |
| `samples/client/petstore/java/restclient-springBoot4-jackson3` | 1.3 | 0 | 0.0 | 0.1 | 0 | 19 | 4 | 14 |
| `samples/client/petstore/java/restclient-springBoot4-jackson3-jspecify` | 1.9 | 0 | 0.0 | 0.2 | 0 | 24 | 7 | 27 |
| `samples/client/petstore/java/restclient-springBoot4-jackson3-jspecify-openapiNullable` | 2.0 | 0 | 0.0 | 0.2 | 0 | 24 | 7 | 27 |
| `samples/client/petstore/java/restclient-swagger2` | 8.4 | 0 | 0.0 | 1.6 | 0 | 83 | 57 | 230 |
| `samples/client/petstore/java/restclient-useSingleRequestParameter` | 8.4 | 0 | 0.0 | 1.6 | 0 | 96 | 57 | 230 |
| `samples/client/petstore/java/restclient-useSingleRequestParameter-static` | 9.4 | 0 | 0.0 | 1.6 | 0 | 96 | 57 | 230 |
| `samples/client/petstore/java/resteasy` | 9.3 | 0 | 0.0 | 1.5 | 0 | 97 | 57 | 230 |
| `samples/client/petstore/java/resttemplate` | 9.9 | 8 | 0.8 | 1.7 | 0 | 127 | 59 | 236 |
| `samples/client/petstore/java/resttemplate-jakarta` | 2.4 | 8 | 3.3 | 0.3 | 0 | 27 | 9 | 53 |
| `samples/client/petstore/java/resttemplate-springBoot4-jackson2` | 1.3 | 8 | 6.0 | 0.1 | 0 | 21 | 4 | 14 |
| `samples/client/petstore/java/resttemplate-springBoot4-jackson3` | 1.3 | 8 | 6.1 | 0.1 | 0 | 21 | 4 | 14 |
| `samples/client/petstore/java/resttemplate-springBoot4-jackson3-jspecify` | 1.9 | 8 | 4.2 | 0.2 | 0 | 25 | 8 | 29 |
| `samples/client/petstore/java/resttemplate-swagger1` | 2.4 | 8 | 3.3 | 0.3 | 0 | 27 | 9 | 53 |
| `samples/client/petstore/java/resttemplate-swagger2` | 2.4 | 8 | 3.3 | 0.3 | 0 | 27 | 9 | 53 |
| `samples/client/petstore/java/resttemplate-withXml` | 8.6 | 8 | 0.9 | 1.6 | 0 | 83 | 57 | 230 |
| `samples/client/petstore/java/retrofit2` | 6.3 | 0 | 0.0 | 1.6 | 0 | 97 | 51 | 240 |
| `samples/client/petstore/java/retrofit2-play26` | 7.0 | 0 | 0.0 | 1.6 | 0 | 82 | 51 | 240 |
| `samples/client/petstore/java/retrofit2rx2` | 6.3 | 0 | 0.0 | 1.6 | 0 | 97 | 51 | 240 |
| `samples/client/petstore/java/retrofit2rx3` | 6.3 | 0 | 0.0 | 1.6 | 0 | 97 | 51 | 240 |
| `samples/client/petstore/java/vertx` | 10.4 | 0 | 0.0 | 1.8 | 0 | 111 | 57 | 230 |
| `samples/client/petstore/java/vertx-no-nullable` | 8.6 | 0 | 0.0 | 1.7 | 0 | 91 | 51 | 240 |
| `samples/client/petstore/java/vertx-supportVertxFuture` | 9.2 | 0 | 0.0 | 1.8 | 0 | 99 | 57 | 230 |
| `samples/client/petstore/java/vertx5` | 8.6 | 0 | 0.0 | 1.8 | 0 | 99 | 57 | 230 |
| `samples/client/petstore/java/vertx5-supportVertxFuture` | 9.1 | 0 | 0.0 | 1.8 | 0 | 99 | 57 | 230 |
| `samples/client/petstore/java/webclient` | 8.1 | 0 | 0.0 | 1.5 | 0 | 83 | 58 | 232 |
| `samples/client/petstore/java/webclient-jakarta` | 8.1 | 0 | 0.0 | 1.5 | 0 | 83 | 57 | 230 |
| `samples/client/petstore/java/webclient-nullable-arrays` | 1.1 | 0 | 0.0 | 0.1 | 0 | 16 | 2 | 7 |
| `samples/client/petstore/java/webclient-springBoot4-jackson3` | 1.3 | 0 | 0.0 | 0.1 | 0 | 21 | 4 | 14 |
| `samples/client/petstore/java/webclient-springBoot4-jackson3-jspecify` | 2.0 | 0 | 0.0 | 0.2 | 0 | 26 | 7 | 27 |
| `samples/client/petstore/java/webclient-swagger2` | 8.3 | 0 | 0.0 | 1.5 | 0 | 83 | 57 | 230 |
| `samples/client/petstore/java/webclient-useSingleRequestParameter` | 9.2 | 0 | 0.0 | 1.5 | 0 | 96 | 57 | 230 |
| `samples/client/petstore/jaxrs-cxf-client` | 0.0 | 0 | 0.0 | 0.2 | 0 | 0 | 3 | 20 |
| `samples/client/petstore/jaxrs-cxf-client-jackson` | 0.0 | 0 | 0.0 | 0.2 | 0 | 0 | 3 | 20 |
| `samples/client/petstore/jaxrs-cxf-client-swagger2` | 0.0 | 0 | 0.0 | 0.2 | 0 | 0 | 3 | 20 |
| `samples/client/petstore/kotlin` | 1.7 | 0 | 0.0 | 0.3 | 0 | 35 | 11 | 0 |
| `samples/client/petstore/kotlin-allOf-discriminator` | 0.7 | 0 | 0.0 | 0.1 | 0 | 27 | 3 | 0 |
| `samples/client/petstore/kotlin-allOf-discriminator-kotlinx-serialization` | 0.9 | 0 | 0.0 | 0.1 | 0 | 30 | 4 | 0 |
| `samples/client/petstore/kotlin-allOf-special-discriminator-kotlinx-serialization` | 0.9 | 0 | 0.0 | 0.1 | 0 | 30 | 3 | 0 |
| `samples/client/petstore/kotlin-array-integer-enum` | 0.7 | 0 | 0.0 | 0.0 | 0 | 26 | 2 | 0 |
| `samples/client/petstore/kotlin-array-nullable-items` | 0.7 | 0 | 0.0 | 0.1 | 0 | 25 | 2 | 0 |
| `samples/client/petstore/kotlin-array-nullable-items-multiplatform` | 0.0 | 0 | 0.0 | 0.1 | 0 | 0 | 2 | 0 |
| `samples/client/petstore/kotlin-array-simple-string-jvm-okhttp4` | 0.6 | 0 | 0.0 | 0.0 | 0 | 24 | 1 | 0 |
| `samples/client/petstore/kotlin-array-simple-string-jvm-retrofit2` | 0.3 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/client/petstore/kotlin-array-simple-string-multiplatform` | 0.3 | 0 | 0.0 | 0.0 | 0 | 16 | 1 | 0 |
| `samples/client/petstore/kotlin-bigdecimal-default-multiplatform` | 0.4 | 0 | 0.0 | 0.0 | 0 | 17 | 2 | 0 |
| `samples/client/petstore/kotlin-bigdecimal-default-okhttp4` | 0.7 | 0 | 0.0 | 0.0 | 0 | 25 | 2 | 0 |
| `samples/client/petstore/kotlin-default-values-jvm-okhttp4` | 0.7 | 0 | 0.0 | 0.0 | 0 | 25 | 2 | 0 |
| `samples/client/petstore/kotlin-default-values-jvm-retrofit2` | 0.3 | 0 | 0.0 | 0.0 | 0 | 18 | 2 | 0 |
| `samples/client/petstore/kotlin-default-values-multiplatform` | 0.4 | 0 | 0.0 | 0.0 | 0 | 17 | 2 | 0 |
| `samples/client/petstore/kotlin-default-values-numbers` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 1 | 0 |
| `samples/client/petstore/kotlin-enum-default-value` | 0.9 | 0 | 0.0 | 0.1 | 0 | 32 | 4 | 0 |
| `samples/client/petstore/kotlin-enum-integers-multiplatform` | 0.0 | 0 | 0.0 | 0.0 | 0 | 0 | 3 | 0 |
| `samples/client/petstore/kotlin-explicit` | 1.7 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 0 |
| `samples/client/petstore/kotlin-gson` | 1.7 | 0 | 0.0 | 0.2 | 0 | 31 | 9 | 0 |
| `samples/client/petstore/kotlin-jackson` | 1.6 | 0 | 0.0 | 0.2 | 0 | 27 | 9 | 0 |
| `samples/client/petstore/kotlin-jackson3` | 1.6 | 0 | 0.0 | 0.3 | 0 | 27 | 9 | 0 |
| `samples/client/petstore/kotlin-json-request-string` | 1.9 | 0 | 0.0 | 0.2 | 0 | 40 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-jackson` | 0.7 | 0 | 0.0 | 0.2 | 0 | 25 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-ktor-gson` | 1.3 | 0 | 0.0 | 0.4 | 0 | 33 | 15 | 0 |
| `samples/client/petstore/kotlin-jvm-ktor-jackson` | 1.0 | 0 | 0.0 | 0.2 | 0 | 23 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-ktor-kotlinx_serialization` | 0.9 | 0 | 0.0 | 0.2 | 0 | 23 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-microprofile-mutiny` | 0.4 | 0 | 0.0 | 0.0 | 0 | 9 | 0 | 0 |
| `samples/client/petstore/kotlin-jvm-okhttp4-coroutines` | 1.8 | 0 | 0.0 | 0.2 | 0 | 31 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-retrofit2-coroutines` | 0.9 | 0 | 0.0 | 0.2 | 0 | 29 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-spring-2-webclient` | 1.1 | 0 | 0.0 | 0.2 | 0 | 17 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-spring-3-restclient` | 1.0 | 0 | 0.0 | 0.3 | 0 | 18 | 11 | 0 |
| `samples/client/petstore/kotlin-jvm-spring-3-webclient` | 1.1 | 0 | 0.0 | 0.2 | 0 | 17 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-spring-4-restclient-jackson3` | 0.3 | 0 | 0.0 | 0.1 | 0 | 10 | 4 | 0 |
| `samples/client/petstore/kotlin-jvm-spring-4-webclient-jackson3` | 0.3 | 0 | 0.0 | 0.1 | 0 | 10 | 4 | 0 |
| `samples/client/petstore/kotlin-jvm-vertx-gson` | 1.3 | 0 | 0.0 | 0.2 | 0 | 28 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-vertx-jackson` | 1.2 | 0 | 0.0 | 0.2 | 0 | 24 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-vertx-jackson-coroutines` | 1.2 | 0 | 0.0 | 0.2 | 0 | 24 | 9 | 0 |
| `samples/client/petstore/kotlin-jvm-vertx-moshi` | 1.3 | 0 | 0.0 | 0.2 | 0 | 32 | 9 | 0 |
| `samples/client/petstore/kotlin-kotlinx-datetime` | 1.7 | 0 | 0.0 | 0.2 | 0 | 37 | 9 | 0 |
| `samples/client/petstore/kotlin-model-prefix-type-mappings` | 1.9 | 0 | 0.0 | 0.5 | 0 | 46 | 15 | 0 |
| `samples/client/petstore/kotlin-modelMutable` | 1.7 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 0 |
| `samples/client/petstore/kotlin-moshi-codegen` | 1.7 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 0 |
| `samples/client/petstore/kotlin-multiplatform` | 0.0 | 0 | 0.0 | 0.2 | 0 | 0 | 9 | 0 |
| `samples/client/petstore/kotlin-multiplatform-allOf-discriminator` | 0.0 | 0 | 0.0 | 0.1 | 0 | 0 | 3 | 0 |
| `samples/client/petstore/kotlin-multiplatform-allOf-special-discriminator` | 0.0 | 0 | 0.0 | 0.1 | 0 | 0 | 3 | 0 |
| `samples/client/petstore/kotlin-multiplatform-kotlinx-datetime` | 0.0 | 0 | 0.0 | 0.2 | 0 | 0 | 9 | 0 |
| `samples/client/petstore/kotlin-name-parameter-mappings` | 0.7 | 0 | 0.0 | 0.1 | 0 | 26 | 3 | 0 |
| `samples/client/petstore/kotlin-nonpublic` | 1.7 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 0 |
| `samples/client/petstore/kotlin-nullable` | 1.7 | 0 | 0.0 | 0.2 | 0 | 35 | 9 | 0 |
| `samples/client/petstore/kotlin-retrofit2` | 0.8 | 0 | 0.0 | 0.2 | 0 | 34 | 9 | 0 |
| `samples/client/petstore/kotlin-retrofit2-jackson` | 0.8 | 0 | 0.0 | 0.2 | 0 | 25 | 9 | 0 |
| `samples/client/petstore/kotlin-retrofit2-kotlinx_serialization` | 1.0 | 0 | 0.0 | 0.2 | 0 | 37 | 9 | 0 |
| `samples/client/petstore/kotlin-retrofit2-rx3` | 0.8 | 0 | 0.0 | 0.2 | 0 | 33 | 9 | 0 |
| `samples/client/petstore/kotlin-string` | 1.7 | 0 | 0.0 | 0.3 | 0 | 35 | 10 | 0 |
| `samples/client/petstore/kotlin-threetenbp` | 1.7 | 0 | 0.0 | 0.3 | 0 | 35 | 10 | 0 |
| `samples/client/petstore/kotlin-uppercase-enum` | 0.8 | 0 | 0.0 | 0.0 | 0 | 30 | 2 | 0 |
| `samples/client/petstore/spring-cloud` | 1.5 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/client/petstore/spring-cloud-async` | 0.5 | 0 | 0.0 | 0.0 | 0 | 4 | 0 | 0 |
| `samples/client/petstore/spring-cloud-auth` | 0.1 | 0 | 0.0 | 0.0 | 0 | 6 | 0 | 0 |
| `samples/client/petstore/spring-cloud-date-time` | 0.3 | 0 | 0.0 | 0.0 | 0 | 2 | 0 | 0 |
| `samples/client/petstore/spring-cloud-deprecated` | 1.3 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/client/petstore/spring-cloud-feign-without-url` | 1.5 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/client/petstore/spring-cloud-no-nullable` | 1.0 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/client/petstore/spring-cloud-spring-pageable` | 0.4 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `samples/client/petstore/spring-cloud-tags` | 1.3 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/client/petstore/spring-http-interface` | 6.3 | 0 | 0.0 | 0.0 | 0 | 72 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-bean-validation` | 6.2 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-noResponseEntity` | 6.1 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-oauth` | 0.4 | 0 | 0.0 | 0.0 | 0 | 6 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-reactive` | 6.1 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-reactive-bean-validation` | 6.2 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-reactive-noResponseEntity` | 6.1 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-springboot-4` | 6.5 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/petstore/spring-http-interface-useHttpServiceProxyFactoryInterfacesConfigurator` | 6.3 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/client/wildcard-accept-header/java` | 1.9 | 0 | 0.0 | 0.0 | 0 | 25 | 1 | 1 |
| `samples/meta-codegen-kotlin/lib` | 0.1 | 0 | 0.0 | 0.0 | 0 | 1 | 1 | 1 |
| `samples/meta-codegen/lib` | 0.1 | 0 | 0.0 | 0.0 | 0 | 1 | 1 | 1 |
| `samples/openapi3/client/extensions/x-auth-id-alias/java/jersey2-java8` | 1.6 | 0 | 0.0 | 0.0 | 0 | 20 | 1 | 4 |
| `samples/openapi3/client/petstore/java/jersey2-java8` | 12.1 | 0 | 0.0 | 2.8 | 0 | 141 | 88 | 348 |
| `samples/openapi3/client/petstore/java/jersey2-java8-special-characters` | 1.8 | 0 | 0.0 | 0.1 | 0 | 23 | 4 | 9 |
| `samples/openapi3/client/petstore/java/jersey2-java8-swagger1` | 3.1 | 0 | 0.0 | 0.3 | 0 | 32 | 9 | 53 |
| `samples/openapi3/client/petstore/java/jersey2-java8-swagger2` | 3.1 | 0 | 0.0 | 0.3 | 0 | 32 | 9 | 53 |
| `samples/openapi3/client/petstore/kotlin` | 2.6 | 0 | 0.0 | 0.0 | 0 | 85 | 0 | 0 |
| `samples/openapi3/client/petstore/kotlin-jvm-retrofit2-coroutines` | 1.6 | 0 | 0.0 | 0.0 | 0 | 84 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud` | 1.4 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-3` | 1.5 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-3-with-optional` | 1.1 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-4-with-optional` | 1.2 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-async` | 1.5 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-date-time` | 0.3 | 0 | 0.0 | 0.0 | 0 | 2 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-http-basic` | 0.4 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-oas3-fakeapi` | 6.9 | 0 | 0.0 | 0.0 | 0 | 68 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-cloud-spring-pageable` | 1.5 | 0 | 0.0 | 0.0 | 0 | 18 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-stubs` | 1.5 | 0 | 0.0 | 0.0 | 0 | 12 | 0 | 0 |
| `samples/openapi3/client/petstore/spring-stubs-skip-default-interface` | 1.4 | 0 | 0.0 | 0.0 | 0 | 12 | 0 | 0 |
| `samples/openapi3/server/petstore/kotlin-springboot` | 0.8 | 0 | 0.0 | 0.1 | 0 | 24 | 3 | 20 |
| `samples/openapi3/server/petstore/kotlin-springboot-reactive` | 0.7 | 0 | 0.0 | 0.1 | 0 | 21 | 3 | 20 |
| `samples/openapi3/server/petstore/spring-boot-4-records` | 0.8 | 0 | 0.0 | 0.1 | 0 | 23 | 2 | 9 |
| `samples/openapi3/server/petstore/spring-boot-oneof` | 3.0 | 0 | 0.0 | 0.0 | 0 | 47 | 2 | 3 |
| `samples/openapi3/server/petstore/spring-boot-oneof-interface` | 2.1 | 0 | 0.0 | 0.0 | 0 | 31 | 1 | 1 |
| `samples/openapi3/server/petstore/spring-boot-oneof-jackson-default-impl` | 0.9 | 0 | 0.0 | 0.0 | 0 | 20 | 1 | 1 |
| `samples/openapi3/server/petstore/spring-boot-oneof-sealed` | 3.0 | 0 | 0.0 | 0.0 | 0 | 47 | 1 | 1 |
| `samples/openapi3/server/petstore/spring-boot-records` | 2.0 | 0 | 0.0 | 0.4 | 0 | 48 | 4 | 39 |
| `samples/openapi3/server/petstore/spring-boot-springdoc` | 1.8 | 0 | 0.0 | 0.0 | 0 | 19 | 1 | 1 |
| `samples/openapi3/server/petstore/springboot` | 1.7 | 0 | 0.0 | 0.0 | 0 | 19 | 1 | 2 |
| `samples/openapi3/server/petstore/springboot-3` | 2.3 | 0 | 0.0 | 0.0 | 0 | 25 | 2 | 2 |
| `samples/openapi3/server/petstore/springboot-3-include-http-request-context` | 2.4 | 0 | 0.0 | 0.0 | 0 | 29 | 1 | 1 |
| `samples/openapi3/server/petstore/springboot-4` | 2.3 | 0 | 0.0 | 0.0 | 0 | 26 | 1 | 1 |
| `samples/openapi3/server/petstore/springboot-4-jspecify` | 1.2 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `samples/openapi3/server/petstore/springboot-4-jspecify-openapiNullable` | 1.2 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `samples/openapi3/server/petstore/springboot-4-jspecify-useOptional` | 1.2 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `samples/openapi3/server/petstore/springboot-delegate` | 7.8 | 0 | 0.0 | 0.1 | 0 | 85 | 2 | 3 |
| `samples/openapi3/server/petstore/springboot-implicitHeaders` | 7.6 | 0 | 0.0 | 0.0 | 0 | 79 | 1 | 1 |
| `samples/openapi3/server/petstore/springboot-source` | 1.4 | 0 | 0.0 | 0.0 | 0 | 18 | 1 | 1 |
| `samples/schema/petstore/ktorm` | 0.3 | 0 | 0.0 | 0.0 | 0 | 16 | 0 | 0 |
| `samples/schema/petstore/ktorm-modelMutable` | 0.2 | 0 | 0.0 | 0.0 | 0 | 8 | 0 | 0 |
| `samples/server/echo_api/kotlin-wiremock` | 0.9 | 0 | 0.0 | 0.0 | 0 | 35 | 0 | 0 |
| `samples/server/others/java-helidon-server/v3/mp-format-test` | 0.1 | 0 | 0.0 | 0.0 | 0 | 6 | 1 | 2 |
| `samples/server/others/java-helidon-server/v4/mp-format-test` | 0.1 | 0 | 0.0 | 0.0 | 0 | 6 | 1 | 2 |
| `samples/server/others/kotlin-server/jaxrs-spec` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `samples/server/others/kotlin-server/jaxrs-spec-array-response` | 0.0 | 0 | 0.0 | 0.0 | 0 | 2 | 0 | 0 |
| `samples/server/others/kotlin-server/polymorphism` | 0.1 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| `samples/server/others/kotlin-server/polymorphism-allof-and-discriminator` | 0.1 | 0 | 0.0 | 0.0 | 0 | 4 | 0 | 0 |
| `samples/server/others/kotlin-server/polymorphism-and-discriminator` | 0.0 | 0 | 0.0 | 0.0 | 0 | 4 | 0 | 0 |
| `samples/server/others/kotlin-server/polymorphism-and-discriminator-disabled-jackson-fix` | 0.0 | 0 | 0.0 | 0.0 | 0 | 4 | 0 | 0 |
| `samples/server/others/kotlin-springboot/allOf-multilevel` | 0.2 | 0 | 0.0 | 0.0 | 0 | 9 | 0 | 0 |
| `samples/server/others/kotlin-springboot/oneOf-discriminator` | 0.2 | 0 | 0.0 | 0.0 | 0 | 9 | 0 | 0 |
| `samples/server/others/kotlin-springboot/oneOf-discriminator-const` | 0.1 | 0 | 0.0 | 0.0 | 0 | 8 | 0 | 0 |
| `samples/server/others/kotlin-springboot/oneOf-enum-discriminator` | 0.2 | 0 | 0.0 | 0.0 | 0 | 9 | 0 | 0 |
| `samples/server/others/springboot-pre-authorize` | 0.2 | 0 | 0.0 | 0.0 | 0 | 6 | 1 | 1 |
| `samples/server/petstore/cpp-restbed/test/java_client_tests/java_client` | 0.0 | 0 | 0.0 | 1.1 | 0 | 0 | 15 | 96 |
| `samples/server/petstore/java-camel` | 1.6 | 0 | 0.0 | 0.2 | 0 | 21 | 3 | 14 |
| `samples/server/petstore/java-camel-oneof-jackson-default-impl` | 0.8 | 0 | 0.0 | 0.0 | 0 | 22 | 0 | 0 |
| `samples/server/petstore/java-dubbo` | 1.0 | 20 | 20.5 | 0.0 | 0 | 16 | 1 | 1 |
| `samples/server/petstore/java-helidon-server/v3/mp` | 3.8 | 0 | 0.0 | 0.9 | 0 | 77 | 50 | 184 |
| `samples/server/petstore/java-helidon-server/v3/se` | 3.4 | 0 | 0.0 | 1.0 | 0 | 78 | 51 | 185 |
| `samples/server/petstore/java-helidon-server/v4/mp` | 3.8 | 0 | 0.0 | 0.9 | 0 | 77 | 50 | 184 |
| `samples/server/petstore/java-helidon-server/v4/se` | 4.0 | 0 | 0.0 | 0.9 | 0 | 84 | 51 | 185 |
| `samples/server/petstore/java-helidon-server/v4/se-uac` | 6.9 | 0 | 0.0 | 0.9 | 0 | 265 | 51 | 185 |
| `samples/server/petstore/java-helidon-server/v4/se-uac-group-by-file-path` | 6.9 | 0 | 0.0 | 0.9 | 0 | 265 | 51 | 185 |
| `samples/server/petstore/java-inflector` | 0.1 | 0 | 0.0 | 0.0 | 0 | 6 | 0 | 0 |
| `samples/server/petstore/java-micronaut-server` | 1.4 | 0 | 0.0 | 0.0 | 0 | 12 | 0 | 0 |
| `samples/server/petstore/java-microprofile` | 1.1 | 0 | 0.0 | 0.3 | 0 | 16 | 9 | 53 |
| `samples/server/petstore/java-msf4j` | 0.4 | 0 | 0.0 | 0.0 | 0 | 12 | 0 | 0 |
| `samples/server/petstore/java-pkmst` | 1.8 | 3 | 1.7 | 0.3 | 0 | 26 | 7 | 21 |
| `samples/server/petstore/java-undertow` | 0.9 | 0 | 0.0 | 0.0 | 0 | 10 | 0 | 0 |
| `samples/server/petstore/java-vertx-web` | 1.3 | 45 | 33.9 | 0.0 | 0 | 21 | 0 | 0 |
| `samples/server/petstore/java-vertx-web-interface-only` | 1.1 | 43 | 41.0 | 0.0 | 0 | 15 | 0 | 0 |
| `samples/server/petstore/java-wiremock` | 1.4 | 0 | 0.0 | 0.0 | 0 | 7 | 0 | 0 |
| `samples/server/petstore/jaxrs-cxf` | 0.2 | 0 | 0.0 | 0.4 | 0 | 5 | 6 | 37 |
| `samples/server/petstore/jaxrs-cxf-annotated-base-path` | 0.1 | 0 | 0.0 | 0.2 | 0 | 3 | 3 | 20 |
| `samples/server/petstore/jaxrs-cxf-cdi` | 0.2 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| `samples/server/petstore/jaxrs-cxf-non-spring-app` | 0.1 | 0 | 0.0 | 0.2 | 0 | 3 | 3 | 20 |
| `samples/server/petstore/jaxrs-cxf-test-data` | 0.4 | 0 | 0.0 | 0.7 | 0 | 6 | 7 | 36 |
| `samples/server/petstore/jaxrs-datelib-j8` | 0.3 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `samples/server/petstore/jaxrs-jersey` | 0.4 | 0 | 0.0 | 0.0 | 0 | 15 | 0 | 0 |
| `samples/server/petstore/jaxrs-resteasy/default` | 0.1 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `samples/server/petstore/jaxrs-resteasy/eap` | 0.1 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| `samples/server/petstore/jaxrs-resteasy/eap-java8` | 0.1 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| `samples/server/petstore/jaxrs-resteasy/eap-joda` | 0.1 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| `samples/server/petstore/jaxrs-resteasy/java8` | 0.1 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `samples/server/petstore/jaxrs-resteasy/joda` | 0.1 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `samples/server/petstore/jaxrs-spec-enum` | 0.0 | 0 | 0.0 | 0.0 | 0 | 0 | 3 | 3 |
| `samples/server/petstore/jaxrs/jersey2` | 0.3 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `samples/server/petstore/jaxrs/jersey2-useTags` | 0.3 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `samples/server/petstore/jaxrs/jersey3` | 0.4 | 0 | 0.0 | 0.0 | 0 | 15 | 0 | 0 |
| `samples/server/petstore/kotlin-misk` | 0.4 | 0 | 0.0 | 0.2 | 0 | 10 | 3 | 20 |
| `samples/server/petstore/kotlin-misk-config` | 0.4 | 0 | 0.0 | 0.2 | 0 | 10 | 3 | 20 |
| `samples/server/petstore/kotlin-server-modelMutable` | 0.6 | 0 | 0.0 | 0.0 | 0 | 34 | 0 | 0 |
| `samples/server/petstore/kotlin-server-required-and-nullable-properties` | 0.1 | 0 | 0.0 | 0.0 | 0 | 4 | 0 | 0 |
| `samples/server/petstore/kotlin-server/javalin` | 0.3 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/server/petstore/kotlin-server/javalin-6` | 0.3 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/server/petstore/kotlin-server/jaxrs-spec` | 0.2 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-server/jaxrs-spec-mutiny` | 0.2 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-server/ktor` | 0.6 | 0 | 0.0 | 0.0 | 0 | 35 | 0 | 0 |
| `samples/server/petstore/kotlin-server/ktor-delegate-pattern` | 0.1 | 0 | 0.0 | 0.7 | 0 | 1 | 40 | 41 |
| `samples/server/petstore/kotlin-server/ktor-delegate-pattern/generated` | 0.8 | 0 | 0.0 | 0.0 | 0 | 47 | 0 | 0 |
| `samples/server/petstore/kotlin-server/ktor2` | 0.7 | 0 | 0.0 | 0.0 | 0 | 35 | 0 | 0 |
| `samples/server/petstore/kotlin-server/ktor2-usetags-false` | 0.6 | 0 | 0.0 | 0.0 | 0 | 38 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-cloud` | 0.7 | 0 | 0.0 | 0.0 | 0 | 16 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-cloud-4` | 0.6 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-declarative-interface` | 0.6 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-declarative-interface-bean-validation` | 0.6 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-declarative-interface-reactive-coroutines` | 0.6 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-declarative-interface-reactive-reactor-wrapped` | 0.6 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-declarative-interface-wrapped` | 0.6 | 0 | 0.0 | 0.0 | 0 | 11 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-default` | 1.2 | 0 | 0.0 | 0.1 | 0 | 26 | 4 | 21 |
| `samples/server/petstore/kotlin-spring-oneof-jackson-default-impl` | 0.4 | 0 | 0.0 | 0.0 | 0 | 16 | 0 | 0 |
| `samples/server/petstore/kotlin-spring-sealed-interfaces` | 0.6 | 0 | 0.0 | 0.0 | 0 | 19 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot` | 0.7 | 0 | 0.0 | 0.1 | 0 | 23 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-3` | 0.7 | 0 | 0.0 | 0.1 | 0 | 22 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-3-no-response-entity` | 0.7 | 0 | 0.0 | 0.1 | 0 | 22 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-4` | 0.7 | 0 | 0.0 | 0.1 | 0 | 22 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-additionalproperties` | 0.7 | 0 | 0.0 | 0.1 | 0 | 22 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-bigdecimal-default` | 0.2 | 0 | 0.0 | 0.0 | 0 | 9 | 1 | 1 |
| `samples/server/petstore/kotlin-springboot-collection-item-annotations` | 0.7 | 0 | 0.0 | 0.1 | 0 | 23 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-delegate` | 1.2 | 0 | 0.0 | 0.0 | 0 | 24 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-delegate-nodefaults` | 1.0 | 0 | 0.0 | 0.0 | 0 | 22 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-include-http-request-context-delegate` | 1.5 | 0 | 0.0 | 0.0 | 0 | 28 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-integer-enum` | 0.2 | 0 | 0.0 | 0.0 | 0 | 10 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-modelMutable` | 1.0 | 0 | 0.0 | 0.1 | 0 | 24 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-multipart-request-model` | 0.2 | 0 | 0.0 | 0.0 | 0 | 11 | 1 | 1 |
| `samples/server/petstore/kotlin-springboot-no-response-entity` | 0.7 | 0 | 0.0 | 0.1 | 0 | 22 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-no-response-entity-delegate` | 1.0 | 0 | 0.0 | 0.0 | 0 | 28 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-paged-model` | 0.4 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-reactive` | 0.9 | 0 | 0.0 | 0.1 | 0 | 20 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-reactive-without-flow` | 0.9 | 0 | 0.0 | 0.1 | 0 | 20 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-request-cookie` | 1.2 | 0 | 0.0 | 0.0 | 0 | 25 | 0 | 0 |
| `samples/server/petstore/kotlin-springboot-sort-validation` | 0.8 | 0 | 0.0 | 0.3 | 0 | 18 | 2 | 33 |
| `samples/server/petstore/kotlin-springboot-source-swagger1` | 1.0 | 0 | 0.0 | 0.1 | 0 | 23 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-source-swagger2` | 1.0 | 0 | 0.0 | 0.1 | 0 | 23 | 3 | 20 |
| `samples/server/petstore/kotlin-springboot-x-kotlin-implements` | 1.3 | 0 | 0.0 | 0.0 | 0 | 32 | 0 | 0 |
| `samples/server/petstore/kotlin-vertx-modelMutable` | 0.8 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/server/petstore/kotlin-wiremock` | 0.9 | 0 | 0.0 | 0.0 | 0 | 29 | 1 | 1 |
| `samples/server/petstore/kotlin-wiremock-responses` | 0.1 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `samples/server/petstore/kotlin/vertx` | 0.8 | 0 | 0.0 | 0.0 | 0 | 17 | 0 | 0 |
| `samples/server/petstore/spring-boot-defaultInterface-unhandledExcp` | 6.9 | 0 | 0.0 | 0.0 | 0 | 69 | 0 | 0 |
| `samples/server/petstore/spring-boot-nullable-set` | 0.3 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `samples/server/petstore/springboot` | 7.6 | 0 | 0.0 | 0.1 | 0 | 80 | 4 | 5 |
| `samples/server/petstore/springboot-api-response-examples` | 0.4 | 0 | 0.0 | 0.0 | 0 | 10 | 1 | 1 |
| `samples/server/petstore/springboot-beanvalidation` | 7.5 | 0 | 0.0 | 0.0 | 0 | 79 | 1 | 1 |
| `samples/server/petstore/springboot-beanvalidation-no-nullable` | 7.8 | 0 | 0.0 | 0.0 | 0 | 80 | 1 | 1 |
| `samples/server/petstore/springboot-builtin-validation` | 7.5 | 0 | 0.0 | 0.0 | 0 | 79 | 1 | 1 |
| `samples/server/petstore/springboot-delegate` | 8.2 | 0 | 0.0 | 0.0 | 0 | 85 | 1 | 1 |
| `samples/server/petstore/springboot-delegate-j8` | 7.9 | 0 | 0.0 | 0.0 | 0 | 86 | 1 | 1 |
| `samples/server/petstore/springboot-delegate-no-response-entity` | 1.9 | 0 | 0.0 | 0.0 | 0 | 22 | 1 | 1 |
| `samples/server/petstore/springboot-file-delegate-optional` | 0.2 | 0 | 0.0 | 0.0 | 0 | 8 | 1 | 1 |
| `samples/server/petstore/springboot-implicitHeaders` | 7.6 | 0 | 0.0 | 0.0 | 0 | 79 | 1 | 1 |
| `samples/server/petstore/springboot-implicitHeaders-annotationLibrary` | 1.4 | 0 | 0.0 | 0.0 | 0 | 18 | 1 | 1 |
| `samples/server/petstore/springboot-include-http-request-context` | 7.7 | 0 | 0.0 | 0.0 | 0 | 79 | 1 | 1 |
| `samples/server/petstore/springboot-lombok-data` | 1.3 | 0 | 0.0 | 0.0 | 0 | 19 | 1 | 1 |
| `samples/server/petstore/springboot-lombok-tostring` | 1.4 | 0 | 0.0 | 0.0 | 0 | 19 | 1 | 1 |
| `samples/server/petstore/springboot-paged-model` | 0.8 | 0 | 0.0 | 0.0 | 0 | 14 | 0 | 0 |
| `samples/server/petstore/springboot-petstore-with-api-response-examples` | 1.9 | 0 | 0.0 | 0.0 | 0 | 22 | 1 | 1 |
| `samples/server/petstore/springboot-reactive` | 7.9 | 0 | 0.0 | 0.0 | 0 | 84 | 1 | 1 |
| `samples/server/petstore/springboot-reactive-noResponseEntity` | 7.7 | 0 | 0.0 | 0.0 | 0 | 84 | 1 | 1 |
| `samples/server/petstore/springboot-sort-validation` | 1.1 | 0 | 0.0 | 0.2 | 0 | 19 | 2 | 30 |
| `samples/server/petstore/springboot-spring-pageable` | 7.0 | 0 | 0.0 | 0.0 | 0 | 73 | 1 | 1 |
| `samples/server/petstore/springboot-spring-pageable-delegatePattern` | 7.2 | 0 | 0.0 | 0.0 | 0 | 80 | 1 | 1 |
| `samples/server/petstore/springboot-spring-pageable-delegatePattern-without-j8` | 7.2 | 0 | 0.0 | 0.0 | 0 | 80 | 1 | 1 |
| `samples/server/petstore/springboot-spring-pageable-without-j8` | 7.0 | 0 | 0.0 | 0.0 | 0 | 73 | 1 | 1 |
| `samples/server/petstore/springboot-spring-provide-args` | 1.0 | 0 | 0.0 | 0.0 | 0 | 15 | 1 | 1 |
| `samples/server/petstore/springboot-useoptional` | 9.9 | 0 | 0.0 | 0.0 | 0 | 127 | 1 | 1 |
| `samples/server/petstore/springboot-virtualan` | 7.6 | 0 | 0.0 | 0.0 | 0 | 79 | 1 | 1 |
| `samples/server/petstore/springboot-x-implements-skip` | 7.0 | 0 | 0.0 | 0.0 | 0 | 84 | 1 | 1 |
| **TOTAL** | 1201.1 | 1191 | 1.0 | 229.4 | 7 | 15214 | 4880 | 20728 |

## 3. Notes

- `modules/openapi-generator` (the generators, `DefaultCodegen`, `DefaultGenerator`, the parser
  and normaliser) holds most of the log statements (`main_log`) and, outside `samples/`, most of
  the test methods.
- The `samples/` rows are client and server projects produced by the generators
  (`bin/generate-samples.sh`) and kept in the repository; the root `pom.xml` lists them only in
  profiles. They make up most rows and most test methods, but their tests exercise generated code,
  not the generator. Few of them have log statements, all in generated Java clients and servers.
- `openapi-generator-cli`, `-maven-plugin`, `-gradle-plugin` and `-online` are small front ends to
  the core library. The root `pom.xml` builds `openapi-generator-core`, `openapi-generator`, `-cli`
  and `-maven-plugin` by default; `-gradle-plugin`, `-mill-plugin` and `-online` are commented out of
  its module list.
- `openapi-generator-core` has few log statements; its classes are used by
  `modules/openapi-generator`.
- `modules/openapi-generator-maven-plugin/src/test/resources/default` and
  `modules/openapi-generator-mill-plugin/example` are test fixtures and examples without log
  statements or tests.
- Limits of the counts that matter here: statements logged through `OnceLogger` are written
  `once(LOGGER).warn(…)`, which the tool's logger pattern does not match, so `main_log` leaves them
  out; `test_methods` counts annotations, so TestNG data-provider rows are not expanded, and the
  maven plugin's JUnit 3-style tests (methods named `test…`, no annotation) count as 0.

## 4. Decision

This survey was written after the harness had been built; the scope below is the one the harness
was built with, recorded here, not a choice made from the table above.

- **Chosen:** the tests of `modules/openapi-generator`. The production code they run, of
  `openapi-generator` and `openapi-generator-core`, is the application
  ([SCHEMA.md §2](SCHEMA.md#2-origin-rules-which-file-a-record-goes-to)). The sources of these
  modules are read in [FINDINGS.md](FINDINGS.md).
- **Left out:** the tests of every other module (`openapi-generator-core`, `-cli`,
  `-maven-plugin`, `-gradle-plugin`, `-online`), the fixture and example projects, and all of
  `samples/`. No reason for leaving them out was recorded when the harness was built
  ([README.md](README.md) states the scope only). The image does not contain `samples/` at all:
  the [Dockerfile](Dockerfile) excludes it because the module's tests do not read it.
