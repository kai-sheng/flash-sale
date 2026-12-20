package io.github.kaisheng.flashsale.common.idempotency;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 先把請求 body 整個讀進記憶體的包裝。
 *
 * <p>請求 body 是串流，只能讀一次。Filter 要先讀來算雜湊，Controller 之後還要再讀一次轉成物件，所以先存成 byte 陣列，每次讀取都重新提供一份。 對應 .NET 的
 * {@code Request.EnableBuffering()}。
 */
class CachedBodyRequest extends HttpServletRequestWrapper {

  private final byte[] body;

  /** 讀出原始請求的整個 body 並保存。 */
  CachedBodyRequest(HttpServletRequest request) throws IOException {
    super(request);
    this.body = request.getInputStream().readAllBytes();
  }

  /** 保存下來的 body。 */
  byte[] body() {
    return body;
  }

  /** 每次呼叫都從頭提供一份 body。 */
  @Override
  public ServletInputStream getInputStream() {
    var source = new ByteArrayInputStream(body);
    return new ServletInputStream() {
      /** {@inheritDoc} */
      @Override
      public boolean isFinished() {
        return source.available() == 0;
      }

      /** {@inheritDoc} */
      @Override
      public boolean isReady() {
        return true;
      }

      /** 這個串流是同步讀取的，不支援非同步監聽。 */
      @Override
      public void setReadListener(ReadListener listener) {
        throw new UnsupportedOperationException();
      }

      /** {@inheritDoc} */
      @Override
      public int read() {
        return source.read();
      }
    };
  }

  /** 以文字方式讀取 body，編碼沒指定時用 UTF-8。 */
  @Override
  public BufferedReader getReader() {
    var encoding = getCharacterEncoding();
    var charset =
        encoding == null ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName(encoding);
    return new BufferedReader(new InputStreamReader(getInputStream(), charset));
  }
}
