package dev.servicebench.soap;

import org.springframework.ws.soap.server.endpoint.annotation.FaultCode;
import org.springframework.ws.soap.server.endpoint.annotation.SoapFault;

/** Rendered by Spring WS as a SOAP fault with fault code {@code Client}. */
@SoapFault(faultCode = FaultCode.CLIENT)
public class ClientFaultException extends RuntimeException {

    public ClientFaultException(String message) {
        super(message);
    }
}
