/*
 * Copyright 2018-2025 Heilbronn University of Applied Sciences
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.dsf.bpe.client.oidc;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.auth0.jwt.exceptions.AlgorithmMismatchException;
import com.auth0.jwt.exceptions.IncorrectClaimException;
import com.auth0.jwt.exceptions.JWTDecodeException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.interfaces.Verification;

import dev.dsf.bpe.api.client.oidc.Configuration;
import dev.dsf.bpe.api.client.oidc.OidcClientException;
import dev.dsf.bpe.client.oidc.JwksImpl.JwksKeyImpl;
import dev.dsf.common.oidc.BaseJwtVerifier;
import dev.dsf.common.oidc.BaseJwtVerifierImpl;
import dev.dsf.common.oidc.BaseOidcClientJersey;
import dev.dsf.common.oidc.Jwks;
import dev.dsf.common.oidc.Jwks.JwksKey;
import dev.dsf.common.oidc.OidcConfiguration;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Form;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

public class OidcClientJersey extends BaseOidcClientJersey
{
	private static final Logger logger = LoggerFactory.getLogger(OidcClientJersey.class);

	private static final java.util.logging.Logger requestDebugLogger;
	static
	{
		requestDebugLogger = java.util.logging.Logger.getLogger(OidcClientJersey.class.getName());
		requestDebugLogger.setLevel(Level.INFO);
	}

	private final String clientId;
	private final char[] clientSecret;
	private final List<String> requiredAudiences = new ArrayList<>();
	private final boolean verifyAuthorizedParty;

	private final BaseJwtVerifier accessTokenVerifier;

	/**
	 * @param baseUrl
	 *            not <code>null</code>
	 * @param discoveryPath
	 *            not <code>null</code>
	 * @param clientId
	 *            not <code>null</code>
	 * @param clientSecret
	 *            not <code>null</code>
	 * @param trustStore
	 *            may be <code>null</code>
	 * @param keyStore
	 *            may be <code>null</code>
	 * @param keyStorePassword
	 *            may be <code>null</code>
	 * @param proxySchemeHostPort
	 *            may be <code>null</code>
	 * @param proxyUserName
	 *            may be <code>null</code>
	 * @param proxyPassword
	 *            may be <code>null</code>
	 * @param userAgentValue
	 *            may be <code>null</code>
	 * @param connectTimeout
	 *            not <code>null</code>
	 * @param readTimeout
	 *            not <code>null</code>
	 * @param logRequestsAndResponses
	 * @param notBeforeIssuedAtExpiresAtLeeway
	 *            not <code>null</code>
	 * @param requiredAudiences
	 *            may be <code>null</code>
	 * @param verifyAuthorizedParty
	 */
	public OidcClientJersey(String baseUrl, String discoveryPath, String clientId, char[] clientSecret,
			KeyStore trustStore, KeyStore keyStore, char[] keyStorePassword, String proxySchemeHostPort,
			String proxyUserName, char[] proxyPassword, String userAgentValue, Duration connectTimeout,
			Duration readTimeout, boolean logRequestsAndResponses, Duration notBeforeIssuedAtExpiresAtLeeway,
			List<String> requiredAudiences, boolean verifyAuthorizedParty)
	{
		super(baseUrl, discoveryPath, trustStore, keyStore, keyStorePassword, proxySchemeHostPort, proxyUserName,
				proxyPassword, userAgentValue, connectTimeout, readTimeout, logRequestsAndResponses);

		this.clientId = clientId;
		this.clientSecret = clientSecret;
		if (requiredAudiences != null)
			this.requiredAudiences.addAll(requiredAudiences);
		this.verifyAuthorizedParty = verifyAuthorizedParty;

		accessTokenVerifier = new BaseJwtVerifierImpl("Access", baseUrl, this::getJwks,
				notBeforeIssuedAtExpiresAtLeeway);
	}

	private void logUnexpectedResponseAndClose(Response response)
	{
		String message = response.readEntity(String.class);
		logger.debug("Unexpected response, status: {} {}, message: {}", response.getStatusInfo().getStatusCode(),
				response.getStatusInfo().getReasonPhrase(), message);
	}

	public DecodedJWT getAccessTokenDecoded() throws OidcClientException
	{
		return getAccessTokenDecoded(getConfiguration(), getJwks());
	}

	public DecodedJWT getAccessTokenDecoded(OidcConfiguration configuration, Jwks jwks) throws OidcClientException
	{
		Objects.requireNonNull(configuration, "configuration");
		Objects.requireNonNull(jwks, "jwks");

		if (!configuration.grantTypesSupported().contains("client_credentials"))
			throw new OidcClientException(
					"OIDC provider does not support Client Credentials Grant, supported grant types: "
							+ configuration.grantTypesSupported());

		String tokenEndpoint = configuration.tokenEndpoint();
		if (tokenEndpoint == null || !tokenEndpoint.startsWith("https://"))
			throw new OidcClientException(
					"Token endpoint URL from OIDC configuration resource is null or does not start with 'https://'");

		Response response = client.target(tokenEndpoint).request(MediaType.APPLICATION_JSON_TYPE)
				.header(HttpHeaders.AUTHORIZATION,
						"Basic " + Base64.getEncoder()
								.encodeToString(new StringBuilder()
										.append(URLEncoder.encode(clientId, StandardCharsets.UTF_8)).append(':')
										.append(URLEncoder.encode(String.valueOf(clientSecret), StandardCharsets.UTF_8))
										.toString().getBytes(StandardCharsets.UTF_8)))
				.post(Entity.form(new Form().param("grant_type", "client_credentials")));

		if (response.getStatus() == Status.OK.getStatusCode())
		{
			TokenResult result = response.readEntity(TokenResult.class);
			return verifyAndDecodeAccessToken(result.getAccessToken(), jwks);
		}
		else
		{
			logUnexpectedResponseAndClose(response);
			throw new OidcClientException("Unexpected response status code " + response.getStatusInfo().getStatusCode()
					+ " " + response.getStatusInfo().getReasonPhrase());
		}
	}

	private DecodedJWT verifyAndDecodeAccessToken(String accessToken, Jwks jwks) throws OidcClientException
	{
		try
		{
			Verification v = accessTokenVerifier.createVerification(accessToken);

			if (requiredAudiences.size() == 1)
				v.withAudience(requiredAudiences.get(0));
			else if (requiredAudiences.size() > 1)
				v.withAudience(requiredAudiences.toArray(String[]::new));

			if (verifyAuthorizedParty)
				v.withClaim("azp", clientId);

			return v.build().verify(accessToken);
		}
		catch (dev.dsf.common.oidc.OidcClientException e)
		{
			throw new OidcClientException(e.getMessage(), e.getCause());
		}
		catch (AlgorithmMismatchException e)
		{
			throw new OidcClientException("JWT verification failed: JWKS/token algorithm mismatch", e);
		}
		catch (SignatureVerificationException e)
		{
			throw new OidcClientException("JWT verification failed: signature invalid", e);
		}
		catch (TokenExpiredException e)
		{
			throw new OidcClientException("JWT verification failed: token expired", e);
		}
		catch (IncorrectClaimException e)
		{
			throw new OidcClientException("JWT verification failed: claim contained unexpected value", e);
		}
		catch (JWTDecodeException e)
		{
			throw new OidcClientException("Unable to parse access token", e);
		}
		catch (JWTVerificationException e)
		{
			throw new OidcClientException("JWT verification failed", e);
		}
	}

	public OidcClientWithDecodedJwt asOidcClientWithDecodedJwt()
	{
		return new OidcClientWithDecodedJwt()
		{
			@Override
			public dev.dsf.bpe.api.client.oidc.Jwks getJwks(Configuration configuration) throws OidcClientException
			{
				try
				{
					return toJwksImpl(OidcClientJersey.this.getJwks(toOidcConfiguration(configuration)));
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			@Override
			public Configuration getConfiguration() throws OidcClientException
			{
				try
				{
					return toConfigurationImpl(OidcClientJersey.this.getConfiguration());
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			@Override
			public DecodedJWT getAccessTokenDecoded(Configuration configuration, dev.dsf.bpe.api.client.oidc.Jwks jwks)
					throws OidcClientException
			{
				try
				{
					return OidcClientJersey.this.getAccessTokenDecoded(toOidcConfiguration(configuration),
							toJwks(jwks));
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			@Override
			public DecodedJWT getAccessTokenDecoded() throws OidcClientException
			{
				try
				{
					return OidcClientJersey.this.getAccessTokenDecoded();
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			private OidcConfiguration toOidcConfiguration(Configuration configuration)
			{
				try
				{
					return new OidcConfiguration(configuration.getIssuer(), configuration.getTokenEndpoint(),
							configuration.getJwksUri(), configuration.getGrantTypesSupported());
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			private dev.dsf.bpe.api.client.oidc.Jwks toJwksImpl(Jwks jwks)
			{
				try
				{
					return new JwksImpl(jwks.getKeys().stream().map(k -> new JwksKeyImpl(k.kid(), k.kty(), k.alg(),
							k.crv(), k.use(), k.keyOps(), k.n(), k.e(), k.x(), k.y())).toList());
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			private Configuration toConfigurationImpl(OidcConfiguration configuration)
			{
				try
				{
					return new ConfigurationImpl(configuration.issuer(), configuration.tokenEndpoint(),
							configuration.jwksUri(), configuration.grantTypesSupported());
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}

			private Jwks toJwks(dev.dsf.bpe.api.client.oidc.Jwks jwks)
			{
				try
				{
					return new Jwks(jwks.getKeys().stream().map(k -> new JwksKey(k.getKid(), k.getKty(), k.getAlg(),
							k.getCrv(), k.getUse(), k.getKeyOps(), k.getN(), k.getE(), k.getX(), k.getY())).toList());
				}
				catch (dev.dsf.common.oidc.OidcClientException e)
				{
					throw new OidcClientException(e.getMessage(), e.getCause());
				}
			}
		};
	}
}