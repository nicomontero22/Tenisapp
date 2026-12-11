package com.tenisreserve.canchas;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

/**
 * La IP real de quien hace el pedido. Detrás de un proxy (Cloud Run, un balanceador, nginx) todos
 * los pedidos llegan desde la IP del proxy, y la del cliente viene en X-Forwarded-For.
 * Ese encabezado lo puede inventar cualquiera, así que solo se lee si el pedido llega desde un proxy
 * de confianza, y se toma la última IP de la lista que no sea de un proxy de confianza.
 */
@Component
public class IpDelCliente {

    /** Solo dígitos, letras hexa, puntos y dos puntos: así nunca se resuelve un nombre por DNS. */
    private static final Pattern IP_LITERAL = Pattern.compile("[0-9a-fA-F:.]{2,45}");

    private final List<IpAddressMatcher> confiables;

    public IpDelCliente(@Value("${app.proxies-confiables}") String proxies) {
        List<IpAddressMatcher> lista = new ArrayList<>();
        Arrays.stream(proxies.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .forEach(red -> lista.add(new IpAddressMatcher(red)));
        this.confiables = List.copyOf(lista);
    }

    public String de(HttpServletRequest pedido) {
        String directa = pedido.getRemoteAddr();
        String reenviada = pedido.getHeader("X-Forwarded-For");
        if (reenviada == null || !esConfiable(directa)) {
            return directa;
        }
        String[] saltos = reenviada.split(",");
        String ip = directa;
        for (int i = saltos.length - 1; i >= 0; i--) {
            String salto = saltos[i].trim();
            if (!IP_LITERAL.matcher(salto).matches()) {
                return ip; // basura en el encabezado: nos quedamos con el último salto válido
            }
            ip = salto;
            if (!esConfiable(salto)) {
                return salto;
            }
        }
        return ip;
    }

    private boolean esConfiable(String ip) {
        if (ip == null || !IP_LITERAL.matcher(ip).matches()) {
            return false;
        }
        for (IpAddressMatcher red : confiables) {
            try {
                if (red.matches(ip)) {
                    return true;
                }
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        return false;
    }
}
