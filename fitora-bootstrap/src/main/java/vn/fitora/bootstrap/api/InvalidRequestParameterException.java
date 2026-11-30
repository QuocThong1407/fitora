package vn.fitora.bootstrap.api;

public final class InvalidRequestParameterException extends IllegalArgumentException {
    private final String parameter;

    public InvalidRequestParameterException(String parameter, String clientMessage) {
        super(clientMessage);
        this.parameter = parameter;
    }

    public String parameter() {
        return parameter;
    }
}
