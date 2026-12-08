> **About this article.** This study is a piece of research carried out with AI assistance, as a continuation of my undergraduate thesis ("SOAP, REST and gRPC in Inter-Service Communication: A Security and Performance Analysis"). The numbers are real measurements: they were obtained by running the setup described below.

The same business logic was written as three services that expose it over three different protocols on Spring Boot; all of them were measured on the same machine, with the same JVM settings and the same load generator. This article first explains what the three approaches are and where they come from, then the experimental setup, and finally the measurement results and the practical conclusions that follow from them.

## 1. Introduction

In a monolithic application, when one module calls another, what happens is a function call: it takes
nanoseconds, the chance of failure is negligible, and the data is passed along as it sits in memory.
When the same application is split into services, this call turns into a network call. Now, on every
call, the data is **serialized** into a format, sent over a **transport protocol**, decoded on the
other side, and the same path is travelled in reverse for the response. Because a single user request
can fan out into dozens of service calls behind the scenes, the cost of these steps is reflected
directly in the system's latency, hardware bill and scalability.

There are three common options today for how to make this call:

- **SOAP**: The enterprise integration standard of the 2000s. XML based, with a contract defined in
  WSDL, and backed by a very large family of standards (WS-*).
- **REST**: A style derived from the architecture of the Web itself. In practice it means
  resource-oriented APIs that carry JSON over HTTP, and it is by far the most widespread approach today.
- **gRPC**: A binary remote procedure call framework built on HTTP/2 and Protocol Buffers, open-sourced
  by Google in 2015. It stands out especially in service-to-service (internal) communication.

General assumptions circulate about these three, such as "gRPC is fast", "SOAP is clunky" and "REST is
good enough". The aim of this study is to measure those assumptions: **how much** faster, **under
what load**, **at what message size**, and **at what cost**?

The questions it tries to answer are these:

1. How large is the latency and throughput difference between three services that do the same work?
2. How does this difference change as the message size grows?
3. How do the protocols scale as the number of concurrent clients increases?
4. How much CPU does the server spend under the same load?
5. How much space does the same data take on the wire in the three formats?

A note: SOAP is a **protocol**, REST is an **architectural style**, and gRPC is a **framework**; in
other words, the three are not really the same kind of thing. What makes the comparison meaningful
is that all three answer the same question in practice: "How does service A ask service B for
something?" Throughout the article all three are referred to simply as "protocols".

---

## 2. What is SOAP?

### 2.1 A brief history

SOAP was designed in 1998 at Microsoft by Dave Winer, Don Box, Bob Atkinson and Mohsen Al-Ghosein.
The goal was to solve the problem that the distributed object technologies of the time (DCOM, CORBA)
could not get through firewalls and could not work across platforms: write the call as XML and send
it over HTTP, which everyone leaves open. SOAP 1.1 was submitted to the W3C as a note in May 2000;
SOAP 1.2 became a W3C Recommendation in June 2003, and its second edition was published in 2007.

The name was originally an abbreviation of *Simple Object Access Protocol*. With version 1.2 this
expansion was officially dropped, because the protocol was neither particularly simple nor limited to
object access. Today SOAP is just a name.

### 2.2 Message structure

A SOAP message is an XML document and consists of the following parts:

- **Envelope**: The root element. It states that the document is a SOAP message and which version it uses.
- **Header**, optional: Carries information outside the business data, such as security tokens,
  transaction context and routing information. All of the WS-* standards live here.
- **Body**: The actual request or response data.
- **Fault**: The error element with a standard structure, placed inside the body when an error occurs.

To tell the service in this study "get product number 42", the entire request that goes over the wire is this:

```xml
<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
  <SOAP-ENV:Header/>
  <SOAP-ENV:Body>
    <ns2:getProductRequest xmlns:ns2="http://servicebench.dev/catalog">
      <ns2:id>42</ns2:id>
    </ns2:getProductRequest>
  </SOAP-ENV:Body>
</SOAP-ENV:Envelope>
```

257 bytes are spent to send a single number (42). This ratio is at the centre of the performance
debates about SOAP, and it is one of the things measured later on.

### 2.3 WSDL and the contract

SOAP's greatest strength is its contract. **WSDL** (Web Services Description Language) defines, in a
machine-readable form, which operations a service offers, which message each operation takes and
which it returns, the data types of those messages (with XML Schema, that is **XSD**), and at which
address and over which protocol the service can be reached. A client takes the WSDL, generates code
with a tool and calls the service in a type-safe way.

There are two paths in service development:

- **Contract-first**: The XSD/WSDL is written first and the code is generated from it. The contract is
  not affected when the code is refactored. Spring Web Services supports only this path; it is also
  the path followed in this study.
- **Code-first**: The classes are written first and the WSDL is generated from them. It is easy to
  start with, but a change in the code can break the contract without anyone noticing.

### 2.4 WS-* standards

What really sets SOAP apart from the others is the family of standards around it. All of them use the
Header mechanism and are independent of the transport layer:

| Standard | What it provides |
|---|---|
| WS-Security | Message-level signing and encryption, identity tokens (e.g. SAML, X.509) |
| WS-Addressing | Addressing and response routing independent of the transport layer |
| WS-ReliableMessaging | Delivery of a message exactly once and in order |
| WS-AtomicTransaction | Distributed transactions across services (two-phase commit) |
| WS-Policy | A machine-readable description of the service's requirements (e.g. "signature required") |
| MTOM | Efficient transfer of binary data as an attachment, without converting it to Base64 |

The critical distinction here is **message-level security**. TLS protects the connection; when the
message passes through an intermediary (e.g. an integration layer), the protection ends there.
WS-Security, on the other hand, signs and encrypts the message itself; no matter how many
intermediaries the message passes through, even if it is written to a queue and read days later, the
signature remains valid. This is one of the main reasons SOAP is still alive in banking, insurance,
public sector and telecom integrations.

### 2.5 Transport

In theory SOAP is transport independent; it can be sent over HTTP, JMS, SMTP or even plain TCP.
In practice HTTP is used almost always, and all calls are made with **POST** to a single address.
Which operation is being called is determined not by the address or the HTTP method, but by the root
element in the body (or the `SOAPAction` header in SOAP 1.1). One consequence of this is that HTTP
features such as caching cannot be used: from HTTP's point of view every call is a POST to the same address.

### 2.6 Strengths and weaknesses

**Strengths**

- A strict, machine-readable and verifiable contract (WSDL + XSD).
- Mature standards for message-level security, reliable delivery and distributed transactions.
- A standard error model (Fault).
- Transport independence; a natural fit with message queues.
- More than twenty years of tooling and enterprise product support.

**Weaknesses**

- Large messages because of XML and the envelope structure; high parsing cost.
- A steep learning curve; the WS-* family is complex and incompatibilities between implementations occur.
- Impractical for browser and mobile clients.
- Because it uses HTTP only as a tunnel, it cannot benefit from what the web infrastructure offers
  (caching, status codes).
- No streaming support.

---

## 3. What is REST?

### 3.1 A brief history

REST (*Representational State Transfer*) is an **architectural style** that Roy Fielding defined in
the doctoral dissertation he completed in 2000 at the University of California, Irvine. Fielding was
one of the principal authors of the HTTP/1.1 specification, and in his dissertation, rather than
inventing something new, he named the principles that explain why the Web scales so well. So REST is
not a protocol or a standard; it is a set of design constraints. There is no REST specification and
no REST version number.

### 3.2 The six constraints

According to Fielding, an architecture must follow these constraints to count as REST:

1. **Client-server**: User interface concerns are separated from data storage concerns; the two sides
   can evolve independently of each other.
2. **Statelessness**: Each request contains everything the server needs to understand it.
   The server does not keep client session state between requests. This is the constraint that makes
   horizontal scaling easy: any request can go to any server replica.
3. **Cacheability**: Responses state whether or not they can be cached. This way some requests can be
   answered without ever reaching the server.
4. **Uniform interface**: The constraint that really sets REST apart from other styles. It has four
   sub-principles: identification of resources (URI), manipulation of resources through
   representations, self-descriptive messages, and driving application state through links (HATEOAS).
5. **Layered system**: The client does not need to know whether the party it is talking to is the
   actual server or an intermediary (load balancer, proxy, cache).
6. **Code on demand** (optional): The server can send executable code to the client
   (such as JavaScript in the browser).

### 3.3 Resources, representations and HTTP methods

The basic abstraction in REST is the **resource**: a product, an order, a list of products. Every
resource has an address (URI), and the client works not with the resource itself but with a
**representation** of it; this is usually JSON. The HTTP method says what is to be done to the resource:

| Method | Meaning | Safe | Idempotent |
|---|---|:---:|:---:|
| GET | Fetch the representation of the resource | Yes | Yes |
| POST | Create a new resource or trigger an operation | No | No |
| PUT | Replace the resource entirely with the given representation | No | Yes |
| PATCH | Partially update the resource | No | No |
| DELETE | Delete the resource | No | Yes |

*Safe* means that the request does not change state on the server; *idempotent* means that sending
the same request more than once gives the same result as sending it once. These two properties are
not decoration: an intermediary being able to cache a GET response, or a client being able to safely
retry a PUT that timed out, relies on this semantic contract.

The result is also reported with HTTP status codes, such as `200 OK`, `201 Created`, `400 Bad Request`,
`404 Not Found` and `500 Internal Server Error`. The same "get product number 42" request becomes
this in REST:

```http
GET /api/products/42 HTTP/1.1
Host: localhost:8081
Accept: application/json
```

There is no request body; everything needed is written in the method and the address.

### 3.4 REST in practice and the maturity model

Most of what is called a "REST API" today does not fully meet Fielding's definition; HATEOAS in
particular is rarely implemented. Leonard Richardson's maturity model summarises this spectrum in four levels:

- **Level 0**: HTTP is used only as a tunnel; a single address, a single method (SOAP's use of HTTP
  corresponds to this).
- **Level 1**: Every resource has its own address.
- **Level 2**: HTTP methods and status codes are used according to their meaning. The vast majority of
  APIs in the industry are at this level; so is the REST service in this study.
- **Level 3**: Responses contain links describing what the client can do next (HATEOAS).

### 3.5 JSON and the contract

REST does not impose a particular data format, but the de facto standard is **JSON**. JSON is human
readable, supported in every language and takes less space than XML. The price is this: it is text
based, field names are repeated in every object, and it carries no schema; in the expression
`"price": 12.5`, it is not JSON itself that says `price` must be a decimal number.

A contract is not mandatory in REST. This gap was later filled by **OpenAPI** (formerly known as Swagger):
a specification that describes endpoints, parameters and schemas, and from which code and
documentation can be generated. However, using OpenAPI is a choice; it is not an inseparable part of
the structure the way WSDL is in SOAP or `.proto` is in gRPC.

### 3.6 Strengths and weaknesses

**Strengths**

- Simple and widespread; every language, every tool and every browser speaks HTTP and JSON.
- Can be tried with `curl` and read by eye; easy to debug.
- Benefits from the whole HTTP infrastructure: caches, proxies, CDNs, load balancers.
- Easy to scale horizontally thanks to statelessness.
- Loose coupling; clients can keep working by ignoring fields they do not recognise.

**Weaknesses**

- No mandatory contract; type safety is provided by additional tools (OpenAPI).
- Text-based JSON is larger and more costly to process than binary formats.
- The problem of returning more data than the client needs (over-fetching) or less (under-fetching).
- Not every operation fits the resource model cleanly (is "cancel the order" a resource or an action?).
- Patterns such as bidirectional streaming are not naturally supported over HTTP/1.1.

---

## 4. What is gRPC?

### 4.1 A brief history

Since the early 2000s Google had been using its own internal RPC infrastructure, called **Stubby**,
for communication between its services. After HTTP/2 was standardised in 2015, Google released a
version of Stubby rebuilt on open standards as open source in the same year under the name **gRPC**.
The project was handed over to the Cloud Native Computing Foundation (CNCF) in 2017. Today the
internal communication of cloud infrastructure software such as Kubernetes, etcd and Envoy is done with gRPC.

The idea behind gRPC is old: **RPC** (Remote Procedure Call) means calling a function in a remote
service as if calling a local function. In this respect gRPC is closer to SOAP's operation-oriented
world than to REST's resource-oriented world; it takes SOAP's "generate code from the contract, call
the operation" model and puts Protocol Buffers and HTTP/2 in place of XML and HTTP/1.1.

### 4.2 Protocol Buffers

**Protocol Buffers** (protobuf) is a language-independent, binary serialization format that Google
open-sourced in 2008, and at the same time an interface definition language (IDL). In gRPC the
contract is a `.proto` file:

```protobuf
service CatalogService {
  rpc GetProduct (GetProductRequest) returns (GetProductResponse);
}

message GetProductRequest {
  int64 id = 1;
}
```

The important thing here is the `= 1` expression: this is the field's **number**, and on the wire it
takes the place of the field name. When protobuf encodes a message it never writes the field name; it
only combines the field number and the wire type into a single tag and then writes the value. Integers
are encoded as **varints**: small numbers take few bytes. As a result, the request message containing
`id = 42` is only **2 bytes** on the wire: `0x08 0x2A` (field 1, varint type; value 42). The same
information was 257 bytes in SOAP.

This design has three consequences:

- **Small messages**: Field names and punctuation are not carried; numbers are encoded in binary.
- **Fast processing**: There is no text parsing, no number-to-text conversion and no escape characters.
- **Mandatory schema**: The byte sequence is meaningless on its own; the `.proto` is needed to read
  it. This also gives the rule for forward and backward compatibility: as long as field numbers do not
  change, adding a new field does not break old clients.

### 4.3 HTTP/2

gRPC uses HTTP/2 as its transport layer and benefits from the following features of it:

- **Multiplexing**: A large number of concurrent streams that do not wait for each other are carried
  over a single TCP connection. In HTTP/1.1 a connection can carry only one request at a time, so
  concurrency is achieved with a connection pool.
- **Binary framing**: The protocol itself consists of binary frames, not text.
- **Header compression (HPACK)**: Repeated headers are not sent again with every request.
- **Flow control**: For each stream and connection, the receiver can limit the sender's rate.

Every gRPC call is an HTTP/2 stream. Messages are framed with a 5-byte prefix (1 byte compression flag,
4 bytes length); the result of the call is reported in the **trailer** headers
(`grpc-status`, `grpc-message`) that arrive at the end of the response. The HTTP status code is usually
200 even if the call fails; the error information is carried in gRPC's own status codes.

### 4.4 The four call types

Because HTTP/2 streams are bidirectional, gRPC goes beyond the request-response pattern:

| Type | Client sends | Server sends | Example use |
|---|---|---|---|
| Unary | 1 message | 1 message | Classic request-response |
| Server streaming | 1 message | N messages | Large result sets, live notifications |
| Client streaming | N messages | 1 message | File upload, bulk data submission |
| Bidirectional streaming | N messages | N messages | Chat, live telemetry |

For a fair comparison, only **unary** calls were measured in this study, because the other three types
have no direct equivalent in REST and SOAP.

### 4.5 What the framework offers

gRPC is not just a wire format; it makes the things that are needed again and again in distributed
systems part of the protocol:

- **Code generation**: Client and server skeletons are generated from the `.proto` in more than ten languages.
- **Deadlines**: The client says "I want this response within 200 ms at the latest"; this information
  is propagated along the call chain and work whose time has run out is cancelled at every link.
- **Cancellation**: When the client gives up, the server is informed.
- **Status codes**: 17 standard codes such as `OK`, `NOT_FOUND`, `INVALID_ARGUMENT`,
  `DEADLINE_EXCEEDED` and `UNAVAILABLE`.
- **Metadata and interceptors**: For cross-cutting concerns such as authentication, tracing
  and logging.
- Built-in mechanisms such as **client-side load balancing, retries and health checking**.

### 4.6 Strengths and weaknesses

**Strengths**

- Small messages and low serialization cost.
- High concurrency on a single connection thanks to HTTP/2 multiplexing.
- A mandatory and strict contract; multi-language code generation.
- Streaming support.
- Deadlines, cancellation and status codes are part of the protocol.

**Weaknesses**

- Messages are not human readable; a special tool (e.g. `grpcurl`) is needed for debugging.
- Because browsers cannot access HTTP/2 frames directly, calling from a browser requires gRPC-Web and a
  proxy.
- It cannot benefit from the HTTP caching infrastructure (all calls are POSTs).
- A single long-lived connection does not get along well with connection-level (L4) load balancers;
  request-level (L7) balancing or client-side balancing is needed.
- It adds a code generation step to the build; the team has to learn how to manage `.proto` files.

---

## 5. Conceptual comparison

| | SOAP | REST | gRPC |
|---|---|---|---|
| What it is | Protocol (W3C standard) | Architectural style | RPC framework |
| First appeared | 1998 (1.1: 2000, 1.2: 2003) | 2000 | 2015 |
| Basic abstraction | Operation | Resource | Procedure |
| Data format | XML | Usually JSON | Protocol Buffers (binary) |
| Transport | Mostly HTTP/1.1; JMS and SMTP are also possible | HTTP (1.1, 2 or 3) | HTTP/2 |
| Contract | WSDL + XSD, mandatory | Optional (OpenAPI) | `.proto`, mandatory |
| Code generation | Yes, mature | Optional | Yes, at the centre of the framework |
| Streaming | None | Limited (SSE, chunked transfer) | Four types, including bidirectional |
| Human readability | Readable but verbose | Very good | None (binary) |
| Browser support | Weak | Native | With gRPC-Web and a proxy |
| HTTP cache | Cannot be used | Used | Cannot be used |
| Error model | SOAP Fault | HTTP status codes | gRPC status codes |
| Security | TLS + message level (WS-Security) | TLS + OAuth 2.0/JWT | TLS/mTLS + token based |
| Deadlines and cancellation | Not in the protocol | Not in the protocol | Part of the protocol |
| Typical use | Enterprise and inter-organisation integration | Public APIs, web and mobile | Internal service-to-service communication |

The same product information in the three formats makes the difference concrete. Product number 42
in this study takes **332 bytes** as JSON, **780 bytes** as XML inside a SOAP envelope, and **215
bytes** as protobuf (including the 5-byte gRPC frame prefix). The error case can be compared as well; when
a product that does not exist is requested:

- **REST** returns a `404 Not Found` status code and an `application/problem+json` document in the body.
- **SOAP** returns a `500` status code and, in the body, a `Fault` element whose `faultcode` value is `Client`.
- **gRPC** returns `200` at the HTTP level; the error is reported with `grpc-status: 5` (`NOT_FOUND`) in
  the trailer.

All three of these error paths are implemented in the source code of the three services.

---

## 6. Technologies used

All three services run on the same language, the same framework and the same JVM; the only thing that changes is the communication layer.
For each protocol, the stack that Spring Boot recommends for that protocol was used, with its default settings.

| Layer | Technology | Version |
|---|---|---|
| Language and runtime | Java (OpenJDK) | 25 |
| Application framework | Spring Boot | 4.2.0 |
| | Spring Framework | 7.1.0 |
| Build | Apache Maven (with the wrapper) | 3.9.16 |
| **REST** server | Spring MVC + embedded Apache Tomcat | Tomcat 11.0.27 |
| REST serialization | Jackson | 3.1.8 |
| **SOAP** server | Spring Web Services + embedded Apache Tomcat | Spring WS 5.1.0 |
| SOAP serialization | JAXB (Jakarta XML Binding) + SAAJ | JAXB 4.0 |
| Code generation from the SOAP contract | `jaxb2-maven-plugin` (xjc) | 4.3.1 |
| **gRPC** server | Spring Boot gRPC starter + grpc-java, on Netty | grpc-java 1.84.1 |
| gRPC serialization | Protocol Buffers | 4.36.2 (proto3) |
| Code generation from the gRPC contract | `protobuf-maven-plugin` + `protoc-gen-grpc-java` | 5.1.12 |
| Load generator: REST client | Spring `RestClient` + Apache HttpClient 5 | 5.6.5 |
| Load generator: SOAP client | Spring WS `WebServiceTemplate` + Apache HttpClient 5 | 5.6.5 |
| Load generator: gRPC client | grpc-java blocking stub | 1.84.1 |
| Latency measurement | HdrHistogram | 2.2.2 |
| Analysis and charts | Python + matplotlib | |

The reasoning behind a few of the choices:

- **Spring Boot 4.2 and gRPC**: With the 4.x series, Spring Boot supports gRPC as a first-class starter
  (`spring-boot-starter-grpc-server`). This made it possible to write all three services with the same
  configuration model, without needing a third-party library.
- **Tomcat and Netty**: The REST and SOAP services run on Tomcat with a thread-per-request
  model (default pool: 200 threads). The gRPC service runs on Netty's event loop
  model. This difference is not an unfairness but part of what is being compared:
  this is the runtime you get when you choose these protocols on Spring Boot.
- **JAXB + SAAJ**: In the default and current versions of Spring WS, the only SOAP message model is SAAJ.
  SAAJ builds the entire message in memory as a DOM tree; this is a decisive cost item for large
  messages and it will be clearly visible in the results.
- **No database**: The data consists of 10,000 products generated from a fixed seed and held in
  memory. A database would have added noise unrelated to the communication cost that is meant to be
  measured.

---

## 7. Implementation: three services, one business logic

### 7.1 Project structure

The project is a Maven project with seven modules:

```
core/            Protocol-independent domain model and business logic (ProductCatalog, OrderProcessor)
soap-contract/   catalog.xsd and the JAXB classes generated from it
grpc-contract/   catalog.proto and the protobuf/gRPC classes generated from it
rest-service/    REST service       (port 8081)
soap-service/    SOAP service       (port 8082, WSDL: /ws/catalog.wsdl)
grpc-service/    gRPC service       (port 9090)
benchmark/       Load generator
scripts/         run-benchmark.sh (starts the services, runs the test), analyze.py (tables and charts)
results/         Raw measurement data, summary tables and charts
```

The most important design decision for making the comparison meaningful is this: **the business logic
lives in one place, the `core` module, and all three services call the same classes.** The services'
own code consists only of the protocol layer: take the request, convert it to a domain object, call
`core`, convert the result to the protocol's type and return it.

### 7.2 Domain model and operations

The example domain is a product catalogue. All three services offer the same three operations:

| Operation | REST | SOAP | gRPC |
|---|---|---|---|
| Get product | `GET /api/products/{id}` | `getProductRequest` | `GetProduct` |
| List products | `GET /api/products?offset=&limit=` | `listProductsRequest` | `ListProducts` |
| Create order | `POST /api/orders` | `createOrderRequest` | `CreateOrder` |

A product consists of 12 fields: integers, decimal numbers, a boolean, short and long strings
and a list of strings. This variety is deliberate, because serialization formats behave differently
with different data types.

```java
public record Product(long id, String sku, String name, String description, String category,
                      double price, String currency, int stock, double rating, boolean available,
                      List<String> tags, long createdAt) {}
```

The create order operation validates the order, looks up the product of each line item in the catalogue,
calculates the total amount and returns a confirmation. The order is not persisted.

### 7.3 REST service

The REST service is an ordinary Spring MVC controller. The domain objects (Java `record`s) are converted
directly to JSON with Jackson; there is no separate transfer object layer in between.

```java
@RestController
@RequestMapping("/api")
public class CatalogController {

    @GetMapping("/products/{id}")
    public Product getProduct(@PathVariable long id) {
        return catalog.get(id);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderConfirmation createOrder(@RequestBody OrderRequest request) {
        return orders.place(request);
    }
}
```

### 7.4 SOAP service

The SOAP service was written contract-first: `catalog.xsd` was defined first, the JAXB classes were
generated from this schema at build time, and the WSDL is derived from the same schema at runtime and
published at `/ws/catalog.wsdl`. The endpoint is matched according to the root element of the incoming message:

```java
@Endpoint
public class CatalogEndpoint {

    @PayloadRoot(namespace = NAMESPACE, localPart = "getProductRequest")
    @ResponsePayload
    public GetProductResponse getProduct(@RequestPayload GetProductRequest request) {
        GetProductResponse response = new GetProductResponse();
        response.setProduct(toXml(catalog.get(request.getId())));
        return response;
    }
}
```

A mapping (`toXml`) from the domain object to the JAXB class is needed here, because the generated
classes belong to the contract, not to the business logic. The same holds for gRPC.

> **A pitfall encountered during development:** When `@EnableWs` was added to the configuration class out of habit, the service
> started but returned 404 to every request. The reason was that Spring Boot's web services auto-configuration
> backs off entirely when it sees `@EnableWs` and does not register the `MessageDispatcherServlet`.
> There is no need to write `@EnableWs` with Spring Boot; writing it does harm.

### 7.5 gRPC service

The gRPC service extends the base class generated from the `.proto` file. Spring Boot automatically
registers every gRPC service bean in the application context with the server:

```java
@Service
public class CatalogGrpcService extends CatalogServiceGrpc.CatalogServiceImplBase {

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<GetProductResponse> observer) {
        Product product;
        try {
            product = catalog.get(request.getId());
        } catch (ProductNotFoundException e) {
            observer.onError(Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
            return;
        }
        observer.onNext(GetProductResponse.newBuilder().setProduct(toProto(product)).build());
        observer.onCompleted();
    }
}
```

### 7.6 A note on developer experience

Writing the three services one after another also offers a comparison that is independent of
performance. The REST service was the one written with the least code: no contract file, no code
generation, no mapping layer. In SOAP and gRPC there is a contract file, a code generation step added
to the build, and hand-written mapping code between the domain objects and the generated classes. In
return, in these two the contract is a single one, it is machine verifiable, and the client code is
generated from the same file too; in REST the client was written by hand.

---

## 8. Experimental method

### 8.1 Environment

| Component | Value |
|---|---|
| Machine | Mac with an Apple M5 Pro processor (model identifier Mac17,8) |
| Cores | 18 (breakdown reported by the operating system: 6 "Super" + 12 "Performance") |
| Memory | 24 GB |
| Operating system | macOS 26.7 |
| JVM | OpenJDK 25.0.5 (Homebrew), G1 garbage collector (default) |
| Service JVM settings | `-Xms2g -Xmx2g`, the same for all three |
| Load generator JVM settings | `-Xms4g -Xmx4g` |
| Network | Loopback interface; client and servers on the same machine |

No protocol-specific setting was made in any of the services: Tomcat's thread pool, gRPC's
executor and the HTTP/2 window sizes are at their default values. TLS and compression (gzip)
are off in all three.

### 8.2 Scenarios

To be able to see how the difference between the protocols changes with message size, four scenarios
were defined:

| Scenario | Operation | Request | Response | What it represents |
|---|---|---|---|---|
| `get-product` | Get a random product | Very small | Small (single product) | Typical point query; the protocol's fixed cost |
| `list-100` | 100 products from a random position | Very small | Medium (100 products) | Paginated list |
| `list-1000` | 1000 products from a random position | Very small | Large (1000 products) | Bulk data transfer; serialization cost |
| `create-order` | Create an order with 10 line items | Medium | Small | Write operation; serialization on the request side |

### 8.3 Load generator

Instead of an off-the-shelf tool (k6, JMeter, ghz), the load generator was written in Java for this study. The reason is this: this study
measures "service-to-service communication", and a service calls another not with an HTTP tool but
with the client library in its own language. For this reason each protocol is called with the client
that a Java service would actually use:

- Spring `RestClient` and Jackson for REST,
- Spring WS `WebServiceTemplate` and JAXB for SOAP,
- the generated blocking stub for gRPC, over a single channel (that is, a single HTTP/2 connection).

The measured time is the **end-to-end** time of a call: converting the domain object to the wire type,
serialization, sending, processing on the server, receiving the response, decoding it and converting
it back to a domain object. All three clients produce the same Java object in the end. The REST and
SOAP clients use the same HTTP client (Apache HttpClient 5, HTTP/1.1, persistent connection pool); so
the difference between the two comes only from the message format and the framework.

Before starting the test, the load generator performs an **equivalence check**: it requests the same
product, the same page and the same order from all three services and verifies that the returned
objects are exactly identical. There would be no point in comparing services that return different
data.

### 8.4 Two load models

Because a single load model can be misleading, two separate models were used:

**Closed loop: "How much can the service handle?"**
There are N concurrent clients; each one sends the next request as soon as the previous response arrives.
Measurements were taken for N = 1, 16, 64 and 256. This model gives the maximum throughput (requests/second). The N = 1 case
is also special: because there is no queueing at all, it shows the "bare" time of a call.

**Open loop: "How long does the caller wait at a given load?"**
Requests are started at a fixed rate, regardless of how quickly responses arrive, and latency is
measured from the moment the request **should have been started**. In a closed loop, when the server
slows down the clients slow down too, and the measurement makes the worst moments look better than
they are; this error is called *coordinated omission*. The open loop prevents it. For each scenario
the rate was chosen as half of the maximum throughput reached by the slowest protocol in the closed
loop; this way the three protocols are compared under a load that is the **same** and that all of
them can handle. This is also the right place to compare server CPU usage between protocols: the
work is the same, the CPU spent is different.

### 8.5 Measured quantities

- **Throughput**: Number of requests completed in the measurement window / duration.
- **Latency**: Mean, p50, p90, p95, p99, p99.9 and the maximum value. Percentiles are computed with HdrHistogram,
  by recording the duration of every request at nanosecond resolution. It is important to look at
  percentiles and not the mean: p99 = 5 ms means that 1% of requests took longer than 5 ms, and when a user
  request fans out into dozens of service calls, that 1% becomes an ordinary occurrence.
- **Server CPU usage**: CPU time spent by the server process in the measurement window / window duration;
  its unit is "cores" (2.0 = two cores fully used). CPU time per request is derived from this.
- **Client CPU usage**: The same measurement for the load generator process. In service-to-service communication the calling
  side is a service too; the CPU it spends is also part of the cost.
- **Memory**: Physical memory usage of the server process (RSS).
- **Message size**: The size in bytes of the request and response bodies in each scenario. HTTP headers
  are not included.
- **Error count**: Failed calls.

### 8.6 Measurement procedure

1. The three services are started with the same JVM settings.
2. The equivalence check is performed and the message sizes are measured.
3. **JIT warm-up**: Every protocol and scenario is run under load for 20 seconds; this data is
   discarded. Because the JVM compiles and optimises frequently executed code while running, measuring
   a JVM that has not warmed up would be misleading.
4. **Closed loop**: In each (scenario, concurrency) cell the three protocols are measured one after another; each measurement
   consists of a 5-second warm-up and a 10-second measurement window.
5. **Open loop**: In each scenario the three protocols are measured one after another at the same fixed rate (again 5 + 10 seconds).
6. Steps 4 and 5 are repeated for **three rounds**. The reported values are the **median** of the three rounds; the summary
   tables also give the lowest and highest values across rounds.

Measuring the protocols one after another in each cell and repeating the whole sweep three times is
meant to prevent slow changes on the machine (warming up, background jobs) from favouring a single protocol. Only
one service is under load at any time; the other two sit idle.

### 8.7 A lesson about the method: the load generator has to be measured too

In the first trial runs REST and SOAP turned out unexpectedly slow: in the `get-product` scenario REST
stayed at about 34 thousand requests per second with 64 concurrent clients. Looking at the server's CPU usage
showed that it was using only 1.4 cores, while the load generator was spending 6.5 cores.
So the bottleneck was not in the server but in the client: at that point the JDK's built-in
`java.net.http.HttpClient` was being used as the HTTP layer, and it was the limiting factor at high concurrency.

When the HTTP layer was replaced with Apache HttpClient 5, REST's throughput in the same scenario rose to about
**129 thousand requests/second**; server CPU usage also rose to 5 cores. These two figures come from short,
single-round trial runs and are not part of the results below; but what they show is
important: **had the wrong load generator been chosen, a completely wrong conclusion such as "REST is half as fast as gRPC"
would have been reached.** All of the measurements below were taken with Apache HttpClient 5, and the
client's CPU usage was also recorded in every measurement.

---

## 9. Results

The main run consisted of 180 separate measurements and a total of **58.4 million requests** were sent. **Not a single request
failed.** The operating system did not record any thermal throttling during the run;
there is nevertheless a small drift between rounds (see section 11). All values below are the median of the three rounds.

### 9.1 Message sizes

| Scenario | | REST (JSON) | SOAP (XML) | gRPC (protobuf) |
|---|---|---:|---:|---:|
| `get-product` | request | (no body) | 257 | 7 |
| | response | 332 | 780 | 215 |
| `list-100` | response | 36,848 | 58,480 | 24,557 |
| `list-1000` | response | 370,610 | 585,710 | 247,861 |
| `create-order` | request | 523 | 1,400 | 182 |
| | response | 121 | 460 | 46 |

The values are body sizes in bytes; the gRPC values include the 5-byte frame prefix.

![Response body size](../results/main/charts-en/payload-response.png)

- Protobuf is the smallest format in every scenario. In the list responses **JSON is 1.5 times and SOAP 2.4 times
  larger than protobuf.**
- The gap widens proportionally for small messages, because the SOAP envelope has a fixed cost:
  in the `create-order` response the same six fields take 46 bytes in protobuf, 121 in JSON and 460 in SOAP (10 times).
- The reason the difference between JSON and protobuf stays at 1.5 times is the structure of the data: most of
  a product is text (name, description, tags), and text is carried with the same bytes in both formats.
  With numerically heavy data the difference would be larger.

Where network bandwidth is limited or billed, this table is a direct cost: a service that returns a
1000-product response 1000 times per second produces about 371 MB/s of data with REST, 586
MB/s with SOAP and 248 MB/s with gRPC.

### 9.2 Latency with a single client: the bare cost of a call

When a single client sends requests one after another there is no queueing; the measured time is the
call itself.

| Scenario | REST p50 | SOAP p50 | gRPC p50 | SOAP / REST |
|---|---:|---:|---:|---:|
| `get-product` | 0.048 ms | 0.171 ms | 0.061 ms | 3.6× |
| `list-100` | 0.145 ms | 1.994 ms | 0.134 ms | 13.8× |
| `list-1000` | 0.782 ms | 19.776 ms | 0.719 ms | 25.3× |
| `create-order` | 0.059 ms | 0.208 ms | 0.064 ms | 3.5× |

- **REST and gRPC are neck and neck.** With small messages REST is slightly faster (48 µs versus 61 µs), with large
  messages gRPC is slightly faster (0.72 ms versus 0.78 ms). The difference is at the level of microseconds.
- **SOAP is by far the slowest and the gap widens as the message grows**: 3.6 times for a single product, 14 times for 100 products,
  25 times for 1000 products. A 1000-product response is under 1 ms in REST and gRPC, and 20 ms in SOAP.
- SOAP's latency grows almost linearly with message size (100 products 2 ms, 1000 products 20 ms); this
  shows that almost all of the time goes into producing and parsing the XML.

### 9.3 Maximum throughput

![Maximum throughput](../results/main/charts-en/throughput.png)

| Scenario | Concurrency | REST | SOAP | gRPC |
|---|---:|---:|---:|---:|
| `get-product` | 1 | 20,561 | 5,835 | 16,306 |
| | 16 | 89,479 | 40,649 | 69,138 |
| | 64 | 122,475 | 47,250 | 76,836 |
| | 256 | **132,019** | 48,767 | 83,106 |
| `list-100` | 1 | 6,842 | 499 | 7,447 |
| | 16 | 49,426 | 4,669 | 42,636 |
| | 64 | **54,767** | 4,650 | 47,945 |
| | 256 | 53,412 | 4,136 | 45,807 |
| `list-1000` | 1 | 1,239 | 50 | 1,390 |
| | 16 | 7,787 | 395 | 9,974 |
| | 64 | 7,960 | 414 | **10,873** |
| | 256 | 7,698 | 180 | 9,717 |
| `create-order` | 1 | 16,887 | 4,757 | 15,738 |
| | 16 | 81,234 | 35,727 | 68,513 |
| | 64 | 96,465 | 39,386 | 77,144 |
| | 256 | **106,861** | 41,202 | 82,033 |

Unit: requests/second. Bold values are the highest throughput in that scenario.

- **With small messages the highest throughput is in REST**: 132 thousand requests per second in `get-product`; gRPC 83 thousand
  (63% of REST), SOAP 49 thousand (37%). This is a result that runs against the expectation that "gRPC is always the
  fastest". What is striking is that the gRPC server uses only 2.9 cores at this point (REST
  uses 5.8 cores): gRPC reaches its limit without exhausting the processor. How this relates to the single
  connection is examined separately in section 9.7.
- **The ranking changes as the message grows.** In `list-100` REST's lead drops to 14%;
  in `list-1000` gRPC moves ahead and serves **37% more** requests than REST. With large messages
  the deciding factor is serialization cost, and protobuf shows its advantage here.
- **SOAP has the lowest throughput in every scenario** and the gap grows with message size: with small messages
  37-39% of REST, 8.5% with 100 products, 5% with 1000 products.
- **SOAP collapses in the heaviest scenario.** In `list-1000`, when concurrency goes from 64 to 256, SOAP's
  throughput drops from 414 to 180, its median latency rises to 1.1 seconds and its p99 to 5.3 seconds, and the variability
  between rounds increases a lot (between 82 and 191). The server's CPU usage jumps to 12 cores
  at this point. There are no errors, but the service is effectively unusable. The most likely explanation is memory pressure:
  SAAJ builds every message in memory as a DOM tree, and building 256 responses of 586 KB at the same time
  strains the 2 GB heap and keeps the garbage collector running constantly. This was not separately verified with garbage collection logs; so it should be read as a proposed explanation. REST and gRPC
  keep their throughput under the same conditions.

### 9.4 Latency under equal load

The throughput table shows the service's limit; but a service does not normally run at its limit. In the
measurement below, requests were sent to all three protocols at the same fixed rate (open loop).

![Latency under fixed load](../results/main/charts-en/open-loop-latency.png)

| Scenario and load | Protocol | p50 | p95 | p99 | p99.9 |
|---|---|---:|---:|---:|---:|
| `get-product` @ 25,000/s | REST | 0.057 | 0.066 | 0.135 | 7.864 |
| | SOAP | 0.303 | 0.402 | 1.222 | 8.438 |
| | gRPC | 0.072 | 0.086 | **0.097** | **1.228** |
| `list-100` @ 2,400/s | REST | 0.186 | 0.197 | 0.282 | 0.607 |
| | SOAP | 2.308 | 2.439 | 3.447 | 4.198 |
| | gRPC | 0.184 | 0.196 | **0.203** | **0.432** |
| `list-1000` @ 200/s | REST | 2.039 | 2.595 | 3.015 | 9.028 |
| | SOAP | 23.101 | 26.313 | 29.704 | 32.539 |
| | gRPC | 2.105 | 2.830 | 2.955 | 9.257 |
| `create-order` @ 21,000/s | REST | 0.062 | 0.071 | 0.128 | 3.074 |
| | SOAP | 0.334 | 0.438 | 1.191 | 6.414 |
| | gRPC | 0.069 | 0.078 | **0.085** | **0.853** |

Unit: milliseconds.

- **At the median REST and gRPC are again neck and neck**; SOAP is 5 times slower with small messages and 11-12 times
  slower with large messages.
- **In tail latency (p99 and beyond) gRPC is more predictable.** In the two small-message scenarios
  gRPC's p99.9 value is 4-6 times below REST's (`get-product`: 1.2 ms versus 7.9 ms;
  `create-order`: 0.85 ms versus 3.1 ms). The same trend is seen in the closed loop as well: with 16 concurrent
  clients the `get-product` p99 is 0.34 ms in gRPC and 0.98 ms in REST; in `list-1000` with 64 clients it is
  8.8 ms for gRPC and 40.8 ms for REST. So although the averages of the two protocols are the same, REST's slowest
  requests are noticeably slower than gRPC's slowest requests.

A note: in the `list-1000` row the median of REST and gRPC (about 2 ms) is higher than the value in the single-client closed loop
measurement (0.7-0.8 ms). 200 requests per second is a very low load; between requests
the processor cores and threads go idle and every request starts "cold". This is a hardware and
operating system effect independent of the protocol, and it affects all three protocols in the same way.

### 9.5 CPU cost

How much processor is spent to do the same work is the quantity that is reflected directly in the bill in a
cloud environment.

**Server CPU under equal load (open loop):**

![Server CPU time per request](../results/main/charts-en/server-cpu-per-request.png)

| Scenario and load | REST | SOAP | gRPC | SOAP / REST |
|---|---:|---:|---:|---:|
| `get-product` @ 25,000/s | 27.9 µs | 131.5 µs | 38.2 µs | 4.7× |
| `list-100` @ 2,400/s | 91.7 µs | 885.8 µs | 87.5 µs | 9.7× |
| `list-1000` @ 200/s | 1,480 µs | 8,765 µs | 1,210 µs | 5.9× |
| `create-order` @ 21,000/s | 32.8 µs | 160.8 µs | 34.1 µs | 4.9× |

Unit: server CPU time per request, microseconds.

In concrete terms: to serve 25,000 `get-product` requests per second, the REST service used 0.7 cores,
the gRPC service 0.96 cores and the SOAP service **3.3 cores**. At moderate load REST and gRPC
are in the same class on the server side; SOAP needs 5 to 10 times more processor for the same work.

**Server and client CPU under heavy load (closed loop, 16 concurrent clients):**

| Scenario | Server REST | Server SOAP | Server gRPC | Client REST | Client SOAP | Client gRPC |
|---|---:|---:|---:|---:|---:|---:|
| `get-product` | 37.9 | 152.3 | 34.6 | 55.0 | 201.0 | 31.3 |
| `list-100` | 132.3 | 1,276 | 88.9 | 157.3 | 2,071 | 78.6 |
| `list-1000` | 1,051 | 14,705 | 557 | 1,120 | 23,179 | 447 |
| `create-order` | 45.5 | 197.5 | 34.7 | 63.9 | 210.7 | 31.8 |

Unit: CPU time per request, microseconds.

- **As load increases, gRPC's CPU efficiency stands out.** Under heavy load the gRPC server spends 9-24% less CPU
  than REST with small messages and 33-47% less with large messages.
- **On the client side the difference is even larger**: in every scenario the gRPC client uses about
  **half** the CPU of the REST client. Because the calling side is a service too in service-to-service communication,
  this is an item that should not be overlooked: the total cost of a call (server + client)
  in `get-product` is 93 µs for REST, 66 µs for gRPC and 353 µs for SOAP.
- **In SOAP the client is even more expensive than the server.** Decoding the 1000-product response takes 23 ms of
  CPU per request on the client; the same work is 0.45 ms in gRPC (about a 50-fold difference).

### 9.6 Memory, startup time and package size

| | REST | SOAP | gRPC |
|---|---:|---:|---:|
| Executable jar size | 20.2 MB | 23.3 MB | 24.5 MB |
| Startup time | 0.56 s | 0.63 s | 0.45 s |
| Idle memory (RSS) | 326 MB | 327 MB | 340 MB |
| Memory after load (RSS) | 1,360 MB | 2,445 MB | 1,526 MB |

In terms of package size, startup time and idle memory usage there is no practical difference between
the three services. The memory figure after load, however, should be read with care: all three services ran with a fixed
2 GB heap, and RSS shows the memory the JVM has touched up to that moment, not what it needs at that moment.
Still, the table says something: REST and gRPC never used part of the heap, **whereas SOAP used all
of it**. This is consistent with the memory pressure explanation in 9.3.

### 9.7 Additional experiment: number of channels in gRPC

Section 9.3 showed that gRPC falls behind REST with small messages and that it does so without exhausting
the processor. The first explanation that comes to mind is this: the gRPC client in the load generator uses a single channel, that is a single HTTP/2
connection, whereas the REST client opens as many connections as there are concurrent clients. gRPC's
own performance guide also recommends spreading calls across multiple channels under high load. To test
this a separate experiment was run: calls to the same gRPC service were distributed in turn across 1, 2, 4 and 8 channels
(3 rounds, 33.4 million requests, no errors).

**With 256 concurrent clients:**

| Scenario | Channels | Throughput (requests/s) | p99 (ms) | Server CPU (µs/request) | Client CPU (µs/request) |
|---|---:|---:|---:|---:|---:|
| `get-product` | 1 | 82,542 | 4.5 | 35.4 | 27.7 |
| | 2 | **89,243** | 6.5 | 55.9 | 34.4 |
| | 4 | 60,899 | 16.1 | 124.1 | 114.5 |
| | 8 | 62,519 | 21.5 | 155.9 | 124.5 |
| `list-100` | 1 | 41,015 | 10.3 | 102.0 | 85.5 |
| | 2 | 46,348 | 16.1 | 132.8 | 108.9 |
| | 4 | **52,626** | 19.6 | 174.9 | 126.4 |
| | 8 | 51,771 | 36.3 | 197.0 | 136.7 |

The result turned out different from what was expected:

- **Adding channels increases throughput to a limited extent**: 8% with 2 channels in `get-product`, 28% with
  4 channels in `list-100`. No number of channels brings gRPC close to REST's throughput of 132 thousand
  in `get-product`.
- **The price is high.** As the number of channels increases, the CPU cost per request rises quickly: with 8 channels
  the server spends 2 to 4.4 times more CPU per request than with a single channel. Tail latency also gets worse
  (p99: from 4.5 ms to 21.5 ms).
- **With small messages, 4 and 8 channels are worse than a single channel**: throughput drops from 82 thousand to 61-63 thousand.

So in this setup the single connection is less a bottleneck for gRPC than a **source of efficiency**. A possible
explanation is this: because all calls on a single connection pass through the same event loop, network write and read
operations are batched naturally (many messages go out with one system call), and because the threads
are constantly busy no wake-up cost arises. When calls are spread across many connections this
batching is lost. In addition, because the client and the server share the same cores on this machine, the increased
CPU usage causes the two to get in each other's way. This explanation was not verified by profiling; on separate machines, over a real network, the result may turn out differently.

The lesson from this is that a general rule ("increase the number of channels under high load") should not be
applied blindly: in this setup the best result was obtained with 1, 2 or 4 channels depending on the scenario, and
the wrong choice reduced throughput by 25%.

---

## 10. Discussion

### 10.1 Why is SOAP so expensive?

SOAP's cost comes from three layers, and all three grow with message size:

1. **XML itself.** Every field is written with an opening and a closing tag, together with a namespace
   prefix. The same data takes 1.6 times more bytes than JSON and 2.4 times more than protobuf; all of these
   bytes have to be produced, copied and parsed.
2. **Double representation.** In Spring WS a message is first turned into a DOM tree with SAAJ, then into Java
   objects with JAXB (the reverse for the response). So every message is built in memory twice. In REST, Jackson
   goes from bytes directly to objects, and in gRPC protobuf again goes directly to objects.
3. **Memory pressure.** DOM trees are large and short-lived; they increase the garbage collector's load and, at high
   concurrency, lead to the collapse seen in 9.3.

Fairness is needed here: what was measured is not "the SOAP protocol" but **the Spring WS + SAAJ + JAXB stack**.
A streaming-based (StAX) SOAP stack would reduce part of this cost. However, this is the performance that someone writing a SOAP
service with Spring Boot gets by default.

### 10.2 Why are REST and gRPC so close?

This was the most surprising result of this study. The common expectation is that gRPC is several times
faster than REST; in the measurement, however, the two came out neck and neck in single-call time. There are a few reasons:

- **JSON serialization is very fast now.** Jackson has been optimised for years, and the JVM's JIT compiler
  optimises these hot code paths very well. The difference between JSON and protobuf, in this data set,
  is 1.5 times in message size and almost zero in CPU at moderate load.
- **The structure of the data.** Most of a product is text. Protobuf's real gain is in numeric and nested
  data; it too copies text as UTF-8.
- **HTTP/1.1 is fast with persistent connections.** On a local network, when connections are kept open, HTTP/1.1's
  per-request cost is low. HTTP/2's multiplexing and header compression gains appear mainly
  in environments with real network latency, where establishing a connection is expensive.
- **gRPC has fixed costs too.** HTTP/2 framing, flow control and the handoffs between the event loop and
  the application threads offset protobuf's gain with small
  messages.

gRPC's advantage showed up in three places in the measurement: **throughput with large messages** (37% more), **CPU efficiency under
heavy load** (by half on the client in particular) and **tail latency** (4-6 times
better at p99.9). So gRPC is not something that "speeds up every call"; it is something that is "more efficient and more
predictable under load".

### 10.3 Protocol or runtime?

Although this study appears to compare three protocols, it actually compares three **stacks**:
Spring MVC and Jackson on Tomcat; Spring WS, SAAJ and JAXB on Tomcat; grpc-java and protobuf on
Netty. This experiment does not separate how much of the measured differences comes from the protocol, how much from the framework and how much
from the threading model. For example, REST's tail latency being worse than gRPC's
may have to do not with JSON but with Tomcat's thread-per-request model or the HTTP/1.1 connection
pool. The client incident in section 8.7 says the same thing: changing only the HTTP client
library changed REST's result fourfold.

The practical takeaway is this: **as much as the choice of protocol, which library that protocol is used with and how
it is configured also matter.** The figures hold for these stacks; in another language or
another framework the ranking may change.

---

## 11. Limitations

The following constraints should be kept in mind when interpreting the results:

- **The client and the servers ran on the same machine.** The load generator and the services shared the same 18
  cores. At high concurrency their combined CPU usage approached the machine's limit (e.g.
  in SOAP, server 7-9 and client 8-10 cores). For this reason the maximum throughput figures show the limit not of the server
  alone but of the **client-server pair on this machine**. The latency under equal load and
  the CPU per request measurements are affected far less by this constraint; they are the more reliable ones in the comparison.
- **No real network.** On the loopback interface there is no latency, packet loss or bandwidth limit. On a real
  network the message size differences (and therefore protobuf's advantage) become more pronounced;
  HTTP/2's multiplexing over a single connection also pays off more when the cost of establishing a connection
  is high.
- **TLS is off.** In production, service-to-service traffic is mostly encrypted. TLS adds cost to all three
  protocols; how this cost is distributed across the protocols was not measured.
- **Compression is off.** gzip largely closes the size disadvantage of XML and JSON, and spends CPU
  in return.
- **A single hardware platform, a single operating system.** The measurements were made on an
  Apple Silicon processor with two different kinds of cores, on macOS. Most production environments are Linux and x86/ARM
  servers; the absolute figures cannot be carried over there, while the ratios can be carried over approximately.
- **Default settings.** None of the stacks was tuned. Each has aspects that can be
  improved internally; section 9.7 is an example of this for gRPC.
- **A single data set.** A text-heavy product catalogue was used. With numerically heavy data, binary
  content or deeply nested data the ratios would be different.
- **Unary calls only.** gRPC's streaming capabilities and SOAP's message-level features such as
  WS-Security were not measured. These are selection criteria outside performance.
- **The business logic is almost negligibly light.** In a real service there are database queries, external calls and business
  rules, and these usually take milliseconds. The protocol's cost takes a much smaller
  share than what was measured here: next to a database query that takes 5 ms, the difference between 48 µs and 61 µs
  is invisible. SOAP's 20 ms cost with large messages, however, stays visible.
- **Short measurement windows and variability between rounds.** Each measurement lasted 10 seconds and was repeated three
  times. In throughput, the difference between rounds (between the highest and the lowest, relative to the median) is
  below 10% in 34 of the 48 cells, with a median of 5.6%. The third round was on average about 6% slower than the first round;
  because the machine ran under full load for a long time, the cause is most likely heating. In addition,
  the machine ran on battery in the first part of the run and on the charger for the rest. Because the protocols were measured one after another
  in each cell, this drift affects all three in a similar way and is not large enough to change the
  ranking; but differences below 5-10% should not be considered significant. Longer windows would make
  extreme percentiles such as p99.9 in particular more stable.

---

## 12. Conclusion and recommendations

### 12.1 Answers to the questions asked at the start

1. **How large is the latency and throughput difference?** REST and gRPC are neck and neck in single-call time (the difference between them
   is microseconds). SOAP is 3.5 times slower with small messages and up to 25 times slower with large messages.
2. **What happens as the message grows?** The REST-gRPC balance shifts in favour of gRPC (37% more
   throughput with 1000 products). SOAP's disadvantage grows quickly.
3. **What happens as concurrency increases?** REST and gRPC keep their throughput. SOAP collapses with large messages and
   high concurrency. Over a single connection, gRPC falls behind REST with small
   messages.
4. **How much CPU does the server spend?** At moderate load REST and gRPC are at the same level; under heavy load gRPC is 9-47%
   more efficient, and by about half on the client side. SOAP needs 5-10 times more CPU for the same work.
5. **How much space does the data take on the wire?** Protobuf is the smallest; JSON is 1.5 times and SOAP 2.4 times larger.

### 12.2 Which one to choose, and when?

The most important conclusion from the measurements is this: **the performance difference between REST and gRPC is not large enough
to decide the choice in most systems; the difference between SOAP and the other two is.** Therefore
the choice between REST and gRPC should most of the time be decided not by performance but by the other properties.

**Choose REST if:**

- The API is public: browsers, mobile applications, business partners, third-party developers.
- Simplicity, ease of debugging and tool support are the priority.
- You can benefit from HTTP caching.
- Your messages are small or medium sized and you are below tens of thousands of requests per second. In this measurement
  REST did not fall behind gRPC under these conditions.

**Choose gRPC if:**

- The communication is between services and you control both ends.
- You want a strict contract generated from a single source and multi-language client generation.
- You need capabilities such as streaming, deadline propagation and cancellation.
- You carry large messages or the load is high: CPU efficiency and tail latency make a difference
  here.
- Bandwidth is limited or billed.

**Choose SOAP if:**

- The other party requires it: banks, public institutions, insurance and telecom systems, legacy
  enterprise applications.
- You really need WS-* standards such as message-level security (WS-Security), reliable delivery or
  distributed transactions.

In a new system, without these requirements, it is not possible to defend SOAP on performance grounds. For an
existing SOAP integration, the most important practical recommendation is **to keep messages small**: SOAP's cost
grows linearly with message size; reducing the page size from 1000 to 100 brings the call time down from 20 ms to
2 ms.

### 12.3 General takeaways

- **Do not decide without measuring.** "gRPC is fast" is a true but incomplete sentence. In this measurement gRPC
  gave lower throughput than REST with small messages and a single connection; with large messages and in tail
  latency, however, it was clearly better.
- **Look at percentiles, not the mean.** The medians of REST and gRPC were the same, while there was a difference of up to
  6 times between their p99.9 values.
- **Measure your load generator too.** Changing the client library changed the result fourfold.
- **Do not forget the cost of the client.** In service-to-service communication every server is at the same time a
  client.

---

## 13. Reproducing the experiment

The full source code, the raw measurement data and the scripts that produce the charts are public on GitHub: [github.com/hasanssahin/rest-soap-grpc](https://github.com/hasanssahin/rest-soap-grpc).

```bash
# Build
./mvnw -DskipTests package

# Full run (about 50 minutes): starts the services, measures, shuts them down
scripts/run-benchmark.sh results/main

# Produce the tables and charts
python3 -m venv .venv && .venv/bin/pip install matplotlib
.venv/bin/python scripts/analyze.py results/main
```

Requirements: JDK 25, Python 3. There is no need to install Maven. On a different machine the absolute numbers will change; the ratios and the ordering are expected to come out similar, but only a measurement can show that. See the `README.md` file in the repository for details.

---

## 14. References

1. Fielding, R. T. (2000). *Architectural Styles and the Design of Network-based Software
   Architectures*. Doctoral dissertation, University of California, Irvine.
   <https://ics.uci.edu/~fielding/pubs/dissertation/top.htm>
2. W3C (2000). *Simple Object Access Protocol (SOAP) 1.1*. W3C Note.
   <https://www.w3.org/TR/2000/NOTE-SOAP-20000508/>
3. W3C (2007). *SOAP Version 1.2 Part 1: Messaging Framework (Second Edition)*. W3C Recommendation.
   <https://www.w3.org/TR/soap12-part1/>
4. W3C (2001). *Web Services Description Language (WSDL) 1.1*. W3C Note. <https://www.w3.org/TR/wsdl>
5. OASIS (2006). *Web Services Security: SOAP Message Security 1.1*.
   <https://docs.oasis-open.org/wss/v1.1/>
6. Fielding, R., Nottingham, M., Reschke, J. (2022). *RFC 9110: HTTP Semantics*.
   <https://www.rfc-editor.org/rfc/rfc9110>
7. Thomson, M., Benfield, C. (2022). *RFC 9113: HTTP/2*. <https://www.rfc-editor.org/rfc/rfc9113>
8. Peon, R., Ruellan, H. (2015). *RFC 7541: HPACK: Header Compression for HTTP/2*.
   <https://www.rfc-editor.org/rfc/rfc7541>
9. Bray, T. (2017). *RFC 8259: The JavaScript Object Notation (JSON) Data Interchange Format*.
   <https://www.rfc-editor.org/rfc/rfc8259>
10. Nottingham, M., Wilde, E., Dalal, S. (2023). *RFC 9457: Problem Details for HTTP APIs*.
    <https://www.rfc-editor.org/rfc/rfc9457>
11. Fowler, M. (2010). *Richardson Maturity Model*.
    <https://martinfowler.com/articles/richardsonMaturityModel.html>
12. gRPC Authors. *gRPC Documentation*. <https://grpc.io/docs/>
13. gRPC Authors. *gRPC over HTTP2*.
    <https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-HTTP2.md>
14. gRPC Authors. *Performance Best Practices*. <https://grpc.io/docs/guides/performance/>
15. Google. *Protocol Buffers: Encoding*. <https://protobuf.dev/programming-guides/encoding/>
16. Tene, G. *HdrHistogram: A High Dynamic Range Histogram*. <https://hdrhistogram.org/>
17. Spring. *Spring Boot Reference Documentation*. <https://docs.spring.io/spring-boot/>
18. Spring. *Spring Web Services Reference Documentation*. <https://docs.spring.io/spring-ws/docs/current/reference/html/>
