package br.ufpb.iago.backend.exception;

public class SlotNotFoundException extends ResourceNotFoundException {
    public SlotNotFoundException() {
        super("Horário não encontrado");
    }
}
