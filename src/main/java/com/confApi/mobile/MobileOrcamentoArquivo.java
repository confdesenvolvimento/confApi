package com.confApi.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.lowagie.text.Document;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

final class MobileOrcamentoArquivo {
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

    static ResponseEntity<byte[]> gerar(JsonNode material, String formato) throws IOException {
        JsonNode cotacao = material.path("cotacao");
        int id = material.path("orcamentoId").asInt();
        int revisao = material.path("revisao").asInt();
        if (!cotacao.isObject() || id <= 0 || revisao <= 0) throw indisponivel();
        List<String> linhas = new ArrayList<>();
        linhas.add(texto(cotacao, "tituloOrcamento", "Orçamento de viagem"));
        linhas.add("Orçamento " + texto(material, "referencia", String.valueOf(id)) + " · Versão " + revisao);
        if (cotacao.path("nomeCliente").isTextual()) linhas.add("Cliente: " + texto(cotacao, "nomeCliente", ""));
        if (material.path("grupos").isArray()) {
            for (JsonNode grupo : material.path("grupos")) {
                for (JsonNode opcao : grupo.path("opcoes")) {
                    linhas.add("");
                    linhas.add(descricao(cotacao, opcao));
                    for (JsonNode trecho : opcao.path("trechos")) {
                        linhas.add(switch (trecho.path("tipo").asText()) {
                            case "I" -> "Ida";
                            case "V" -> "Volta";
                            default -> "Trecho";
                        });
                        for (JsonNode familia : trecho.path("familias")) {
                            linhas.add(texto(familia, "nome", "Família tarifária") + " · " + moeda(familia));
                        }
                    }
                }
            }
        }
        for (JsonNode opcao : material.path("opcoes")) {
            linhas.add("");
            linhas.add(descricao(cotacao, opcao));
            int ordem = 0;
            for (JsonNode grupo : opcao.path("grupos")) {
                linhas.add("Quarto " + ++ordem);
                for (JsonNode quarto : grupo.path("quartos")) {
                    linhas.add(texto(quarto, "nome", "Acomodação") + " · " + texto(quarto, "regime", "Regime a confirmar") + " · " + moeda(quarto));
                }
            }
        }
        String observacao = texto(cotacao, "descricaoOrcamento", "");
        if (!observacao.isBlank()) { linhas.add(""); linhas.add(observacao); }
        if (linhas.size() > 1200) throw new MobileFailure(422, "MATERIAL_EXCEDIDO");
        byte[] bytes;
        MediaType tipo;
        switch (formato) {
            case "pdf" -> { bytes = pdf(linhas); tipo = MediaType.APPLICATION_PDF; }
            case "png" -> { bytes = png(pdf(linhas)); tipo = MediaType.IMAGE_PNG; }
            case "txt" -> { bytes = String.join("\n", linhas).getBytes(StandardCharsets.UTF_8); tipo = new MediaType("text", "plain", StandardCharsets.UTF_8); }
            default -> throw new MobileFailure(404, "ROTA_INDISPONIVEL");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(tipo)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("orcamento-" + id + "-v" + revisao + "." + formato).build().toString()).body(bytes);
    }

    private static String descricao(JsonNode cotacao, JsonNode opcao) {
        int id = opcao.path("itemId").asInt();
        for (JsonNode item : cotacao.path("itens")) {
            if (item.path("codgOrcamentoItem").asInt() == id) {
                return texto(opcao, "codigo", "Opção") + " · " + texto(item, "descricao", "Opção de viagem");
            }
        }
        return texto(opcao, "codigo", "Opção de viagem");
    }

    private static String texto(JsonNode node, String campo, String padrao) {
        String texto = node.path(campo).asText(padrao).strip();
        if (texto.isEmpty()) return padrao;
        return texto.length() > 2000 ? texto.substring(0, 2000) : texto;
    }

    private static String moeda(JsonNode item) {
        if (!item.path("valorTotal").isNumber()) return "Valor sob consulta";
        NumberFormat formato = NumberFormat.getCurrencyInstance(PT_BR);
        try { formato.setCurrency(Currency.getInstance(item.path("moeda").asText("BRL"))); }
        catch (IllegalArgumentException ignored) { return item.path("valorTotal").asText() + " " + item.path("moeda").asText(); }
        return formato.format(item.path("valorTotal").decimalValue());
    }

    private static byte[] pdf(List<String> linhas) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document documento = new Document();
        try {
            PdfWriter.getInstance(documento, bytes);
            documento.open();
            documento.add(new Paragraph(linhas.get(0), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 19, new Color(0, 82, 132))));
            var fonte = FontFactory.getFont(FontFactory.HELVETICA, 11, new Color(24, 41, 64));
            for (String linha : linhas.subList(1, linhas.size())) documento.add(new Paragraph(linha.isBlank() ? " " : linha, fonte));
        } catch (Exception ex) {
            throw indisponivel();
        } finally {
            documento.close();
        }
        return bytes.toByteArray();
    }

    private static byte[] png(byte[] pdf) throws IOException {
        try (PDDocument doc = PDDocument.load(pdf)) {
            if (doc.getNumberOfPages() > 12) throw new MobileFailure(422, "IMAGEM_EXCEDIDA_USE_PDF");
            PDFRenderer renderer = new PDFRenderer(doc);
            BufferedImage conjunto = null;
            int altura = 0;
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                BufferedImage pagina = renderer.renderImageWithDPI(i, 90);
                if (conjunto == null) conjunto = new BufferedImage(pagina.getWidth(), pagina.getHeight() * doc.getNumberOfPages(), BufferedImage.TYPE_INT_RGB);
                var desenho = conjunto.createGraphics();
                try { desenho.drawImage(pagina, 0, altura, null); }
                finally { desenho.dispose(); pagina.flush(); }
                altura += pagina.getHeight();
            }
            if (conjunto == null) throw indisponivel();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(conjunto, "png", bytes);
            conjunto.flush();
            return bytes.toByteArray();
        }
    }

    private static MobileFailure indisponivel() { return new MobileFailure(502, "MATERIAL_INDISPONIVEL"); }
}
